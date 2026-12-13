using System.Buffers.Binary;
using System.Collections.Concurrent;
using System.Diagnostics;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Makaretu.Dns;
using NAudio.CoreAudioApi;
using NAudio.Wave;
using QRCoder;

namespace FamSoundWindows;

internal static class ProtocolConstants
{
    public const int ControlPort = 52410;
    public const int UdpPort = 52411;
    public const int WebUiPort = 52412;
    public const int FastBeaconPort = 52413;
    public const int FastPairPort = 52414;
    public const int HeaderSize = 24;
    public const byte Magic0 = 0x46;
    public const byte Magic1 = 0x53;
    public const byte Version = 1;

    public const byte TypeAudioDownlink = 0x01;
    public const byte TypeAudioUplink = 0x02;
    public const byte TypeClockSyncReq = 0x03;
    public const byte TypeClockSyncResp = 0x04;
    public const byte TypeControlJson = 0x05;

    public const ushort FlagStereo = 1 << 0;
    public const ushort FlagEncrypted = 1 << 1;

    public const byte DirDesktopToAndroid = 0x01;
    public const byte DirAndroidToDesktop = 0x02;

    public const int FrameBytes = 960; // 5 ms @ 48 kHz Stereo 16-bit PCM
}

internal sealed class CryptoSession : IDisposable
{
    private static readonly byte[] HkdfInfo = Encoding.UTF8.GetBytes("FamSoundTracker-v1-AES256GCM");
    private readonly byte[] _key;
    private readonly AesGcm _aesGcm;

    private CryptoSession(byte[] key)
    {
        _key = key;
        _aesGcm = new AesGcm(key, 16);
    }

    public static CryptoSession Derive(ECDiffieHellman localEcdh, byte[] peerSpkiBytes, string pairingCode, byte[] salt)
    {
        using var peer = ECDiffieHellman.Create();
        peer.ImportSubjectPublicKeyInfo(peerSpkiBytes, out _);
        var shared = localEcdh.DeriveRawSecretAgreement(peer.PublicKey);

        var codeBytes = Encoding.UTF8.GetBytes(pairingCode.Trim());
        var ikm = new byte[shared.Length + codeBytes.Length];
        Buffer.BlockCopy(shared, 0, ikm, 0, shared.Length);
        Buffer.BlockCopy(codeBytes, 0, ikm, shared.Length, codeBytes.Length);

        var derivedKey = HKDF.DeriveKey(HashAlgorithmName.SHA256, ikm, 32, salt, HkdfInfo);
        CryptographicOperations.ZeroMemory(shared);
        CryptographicOperations.ZeroMemory(ikm);
        return new CryptoSession(derivedKey);
    }

    public byte[] ComputeAuthTag(string label)
    {
        using var hmac = new HMACSHA256(_key);
        return hmac.ComputeHash(Encoding.UTF8.GetBytes(label));
    }

    public bool VerifyAuthTag(string label, byte[] remoteTag) =>
        CryptographicOperations.FixedTimeEquals(ComputeAuthTag(label), remoteTag);

    public byte[] EncryptPacket(byte direction, byte packetType, ushort flags, long sequence, long timestampUs, ReadOnlySpan<byte> plaintext)
    {
        var header = new byte[ProtocolConstants.HeaderSize];
        EncodeHeader(header, packetType, (ushort)(flags | ProtocolConstants.FlagEncrypted), sequence, timestampUs, (ushort)(plaintext.Length + 16));

        var nonce = BuildNonce(direction, packetType, sequence, 1);
        var outPacket = new byte[ProtocolConstants.HeaderSize + plaintext.Length + 16];
        Buffer.BlockCopy(header, 0, outPacket, 0, ProtocolConstants.HeaderSize);

        var ciphertextSpan = outPacket.AsSpan(ProtocolConstants.HeaderSize, plaintext.Length);
        var tagSpan = outPacket.AsSpan(ProtocolConstants.HeaderSize + plaintext.Length, 16);
        _aesGcm.Encrypt(nonce, plaintext, ciphertextSpan, tagSpan, header);
        return outPacket;
    }

    public byte[] DecryptPayload(byte direction, ReadOnlySpan<byte> header, ReadOnlySpan<byte> payload, out byte packetType, out long sequence, out long tsUs)
    {
        packetType = header[3];
        sequence = BinaryPrimitives.ReadInt64BigEndian(header.Slice(6, 8));
        tsUs = BinaryPrimitives.ReadInt64BigEndian(header.Slice(14, 8));
        var nonce = BuildNonce(direction, packetType, sequence, 1);

        var cipherLen = payload.Length - 16;
        var plaintext = new byte[cipherLen];
        _aesGcm.Decrypt(nonce, payload[..cipherLen], payload[cipherLen..], plaintext, header);
        return plaintext;
    }

    private static byte[] BuildNonce(byte direction, byte packetType, long sequence, short epoch)
    {
        var nonce = new byte[12];
        nonce[0] = direction;
        nonce[1] = packetType;
        BinaryPrimitives.WriteInt64BigEndian(nonce.AsSpan(2, 8), sequence);
        BinaryPrimitives.WriteInt16BigEndian(nonce.AsSpan(10, 2), epoch);
        return nonce;
    }

    private static void EncodeHeader(Span<byte> dst, byte type, ushort flags, long seq, long tsUs, ushort payloadLen)
    {
        dst[0] = ProtocolConstants.Magic0;
        dst[1] = ProtocolConstants.Magic1;
        dst[2] = ProtocolConstants.Version;
        dst[3] = type;
        BinaryPrimitives.WriteUInt16BigEndian(dst.Slice(4, 2), flags);
        BinaryPrimitives.WriteInt64BigEndian(dst.Slice(6, 8), seq);
        BinaryPrimitives.WriteInt64BigEndian(dst.Slice(14, 8), tsUs);
        BinaryPrimitives.WriteUInt16BigEndian(dst.Slice(22, 2), payloadLen);
    }

    public void Dispose() => _aesGcm.Dispose();
}

internal sealed class ConnectedPhoneSession : IDisposable
{
    public required string Id { get; init; }
    public required string Name { get; init; }
    public required TcpClient TcpClient { get; init; }
    public required NetworkStream Stream { get; init; }
    public required IPAddress RemoteIp { get; init; }
    public required int ClientUdpPort { get; init; }
    public required bool UseTcpAudio { get; init; }
    public required CryptoSession Crypto { get; init; }
    public SemaphoreSlim SendLock { get; } = new(1, 1);

    public void Dispose()
    {
        try { TcpClient.Close(); } catch { }
        Crypto.Dispose();
        SendLock.Dispose();
    }
}

internal static class Program
{
    private static readonly Stopwatch MonoClock = Stopwatch.StartNew();
    private static long MonotonicUs() => (long)(MonoClock.ElapsedTicks * 1_000_000.0 / Stopwatch.Frequency);

    private static readonly ConcurrentDictionary<string, ConnectedPhoneSession> ActivePhones = new();
    private static readonly ConcurrentDictionary<string, NearbyPhoneDto> NearbyPhones = new();
    private static readonly object UdpSendLock = new();
    private static readonly object FastPairSendLock = new();
    private static long _audioSeq = 1;
    private static long _syncSeq = 1;
    private static long _controlSeq = 1;

    public static async Task Main()
    {
        var pairingCode = RandomNumberGenerator.GetInt32(100000, 999999).ToString();
        var hostName = Dns.GetHostName();
        var lanIp = GetLanIpAddress();

        using var deviceEnumerator = new MMDeviceEnumerator();
        var defaultRender = deviceEnumerator.GetDefaultAudioEndpoint(DataFlow.Render, Role.Multimedia);

        var appState = new CompanionAppState
        {
            HostIp = lanIp,
            HostName = hostName,
            PairingCode = pairingCode,
            LaptopVolume = defaultRender.AudioEndpointVolume.MasterVolumeLevelScalar,
            LaptopMuted = defaultRender.AudioEndpointVolume.Mute
        };

        void SyncStatePeers()
        {
            var list = ActivePhones.Values
                .Select(p =>
                {
                    var isUsb = IPAddress.IsLoopback(p.RemoteIp) ||
                                (p.RemoteIp.IsIPv4MappedToIPv6 && IPAddress.IsLoopback(p.RemoteIp.MapToIPv4()));
                    var transport = isUsb ? "USB ADB" : (p.UseTcpAudio ? "TCP" : "Wi-Fi UDP");
                    return new ConnectedPhoneDto(p.Id, p.Name, p.RemoteIp.ToString(), transport);
                })
                .ToList();
            appState.Update(s =>
            {
                s.ConnectedPhones = list;
                s.IsConnected = list.Count > 0;
                s.ConnectedAndroidName = list.Count == 1 ? list[0].name : (list.Count > 1 ? $"{list.Count} Phone Speakers" : null);
                s.ConnectionStatus = !s.IsGroupHostEnabled
                    ? "Wi-Fi Group Host Off"
                    : list.Count == 0
                        ? "Wi-Fi Group Active — Waiting for phones"
                        : $"Streaming to {list.Count} phone speaker(s)";
            });
        }

        void BroadcastControlToAllPhones(object payloadObj)
        {
            var jsonBytes = Encoding.UTF8.GetBytes(JsonSerializer.Serialize(payloadObj));
            var seq = Interlocked.Increment(ref _controlSeq);
            var ts = MonotonicUs();
            foreach (var peer in ActivePhones.Values)
            {
                try
                {
                    var pkt = peer.Crypto.EncryptPacket(ProtocolConstants.DirDesktopToAndroid, ProtocolConstants.TypeControlJson, 0, seq, ts, jsonBytes);
                    peer.SendLock.Wait();
                    try { peer.Stream.Write(pkt, 0, pkt.Length); } finally { peer.SendLock.Release(); }
                }
                catch { }
            }
        }

        void ApplyWindowsVolume(float? vol, bool? muted)
        {
            if (vol.HasValue)
            {
                var clamped = Math.Clamp(vol.Value, 0f, 1f);
                defaultRender.AudioEndpointVolume.MasterVolumeLevelScalar = clamped;
                appState.Update(s => s.LaptopVolume = clamped);
            }
            if (muted.HasValue)
            {
                defaultRender.AudioEndpointVolume.Mute = muted.Value;
                appState.Update(s => s.LaptopMuted = muted.Value);
            }
            BroadcastControlToAllPhones(new
            {
                command = "LAPTOP_VOLUME_STATE",
                laptopVolume = appState.LaptopVolume,
                laptopMuted = appState.LaptopMuted
            });
        }

        using var fastPairUdp = new UdpClient(ProtocolConstants.FastPairPort) { EnableBroadcast = true };

        void SendFastPairInvite(string phoneIp, int invitePort)
        {
            if (!appState.IsGroupHostEnabled) return;
            try
            {
                var matchedHostIp = PickHostIpForTarget(phoneIp) ?? appState.HostIp;
                var inviteJson = JsonSerializer.Serialize(new
                {
                    magic = "FST1_INVITE",
                    hostName = appState.HostName,
                    hostIp = matchedHostIp,
                    controlPort = ProtocolConstants.ControlPort,
                    udpPort = ProtocolConstants.UdpPort,
                    pairingCode = appState.PairingCode,
                    os = "Windows (WASAPI)"
                });
                var bytes = Encoding.UTF8.GetBytes(inviteJson);
                var ep = new IPEndPoint(IPAddress.Parse(phoneIp), invitePort > 0 ? invitePort : ProtocolConstants.FastPairPort);
                lock (FastPairSendLock)
                {
                    fastPairUdp.Send(bytes, bytes.Length, ep);
                }
                _ = Task.Run(async () =>
                {
                    await Task.Delay(80);
                    try
                    {
                        lock (FastPairSendLock)
                        {
                            fastPairUdp.Send(bytes, bytes.Length, ep);
                        }
                    }
                    catch { }
                });
                Console.WriteLine($"[Fast-Pair] Sent Wi-Fi group invite to {phoneIp}:{ep.Port}");
            }
            catch (Exception ex)
            {
                Console.WriteLine($"[Fast-Pair] Failed for {phoneIp}: {ex.Message}");
            }
        }

        // mDNS advertisement
        var sd = new ServiceDiscovery();
        var svc = new ServiceProfile($"FamSound-{hostName}", "_famsound._tcp", ProtocolConstants.ControlPort);
        svc.AddProperty("name", hostName);
        svc.AddProperty("os", "Windows (WASAPI)");
        svc.AddProperty("ver", "1");
        svc.AddProperty("udpPort", ProtocolConstants.UdpPort.ToString());
        svc.AddProperty("groupHost", "1");
        svc.AddProperty("oneClick", appState.OneClickPairEnabled ? "1" : "0");
        sd.Advertise(svc);

        using var webDashboard = new WebDashboardServer(
            port: ProtocolConstants.WebUiPort,
            state: appState,
            onVolumeCommand: ApplyWindowsVolume,
            onSourcesCommand: (sysAudio, micEnabled, micGain) =>
            {
                appState.Update(s =>
                {
                    s.SystemAudioEnabled = sysAudio;
                    s.MicEnabled = micEnabled;
                    s.MicGain = Math.Clamp(micGain, 0f, 1.5f);
                });
            },
            onStreamCommand: (action, peerId) =>
            {
                if (action == "pause") appState.Update(s => s.IsPaused = true);
                else if (action == "resume") appState.Update(s => s.IsPaused = false);
                else if (action == "disconnect")
                {
                    if (!string.IsNullOrEmpty(peerId))
                    {
                        if (ActivePhones.TryRemove(peerId, out var removed))
                        {
                            removed.Dispose();
                            SyncStatePeers();
                        }
                    }
                    else
                    {
                        foreach (var kv in ActivePhones)
                        {
                            if (ActivePhones.TryRemove(kv.Key, out var removed)) removed.Dispose();
                        }
                        SyncStatePeers();
                    }
                }
            },
            onRotateCode: () =>
            {
                var nextCode = RandomNumberGenerator.GetInt32(100000, 999999).ToString();
                appState.Update(s => s.PairingCode = nextCode);
                return nextCode;
            },
            onToggleGroupHost: enabled =>
            {
                appState.Update(s => s.IsGroupHostEnabled = enabled);
                if (enabled)
                {
                    sd.Advertise(svc);
                }
                else
                {
                    sd.Unadvertise(svc);
                    foreach (var kv in ActivePhones)
                    {
                        if (ActivePhones.TryRemove(kv.Key, out var removed)) removed.Dispose();
                    }
                }
                SyncStatePeers();
            },
            onFastPairInvite: SendFastPairInvite,
            onToggleOneClickPair: enabled =>
            {
                appState.Update(s => s.OneClickPairEnabled = enabled);
                svc.AddProperty("oneClick", enabled ? "1" : "0");
            },
            onFastPairAll: () =>
            {
                if (!appState.IsGroupHostEnabled) return;
                var activeIps = ActivePhones.Values.Select(p => p.RemoteIp.ToString()).ToHashSet();
                foreach (var phone in NearbyPhones.Values)
                {
                    if (!activeIps.Contains(phone.ip))
                    {
                        SendFastPairInvite(phone.ip, phone.invitePort);
                    }
                }
            },
            onSyncUsb: () => _ = Task.Run(() => SyncUsbAdbBridgeAsync(appState))
        );
        webDashboard.Start(openBrowser: true);

        // Automated USB ADB reverse bridge monitor (every 3s)
        _ = Task.Run(async () =>
        {
            while (true)
            {
                await SyncUsbAdbBridgeAsync(appState);
                await Task.Delay(3000);
            }
        });

        // Listen for nearby Android phone presence beacons on UDP port 52414
        _ = Task.Run(async () =>
        {
            while (true)
            {
                try
                {
                    var res = await fastPairUdp.ReceiveAsync();
                    var raw = Encoding.UTF8.GetString(res.Buffer);
                    if (!raw.Contains("FST1_PHONE")) continue;
                    using var doc = JsonDocument.Parse(raw);
                    var root = doc.RootElement;
                    if (root.TryGetProperty("magic", out var m) && m.GetString() == "FST1_PHONE")
                    {
                        var phoneIp = NormalizeIp(res.RemoteEndPoint.Address).ToString();
                        var id = root.TryGetProperty("id", out var idEl) ? idEl.GetString() ?? $"phone-{phoneIp}" : $"phone-{phoneIp}";
                        var name = root.TryGetProperty("name", out var nEl) ? nEl.GetString() ?? "Android Phone" : "Android Phone";
                        var invitePort = root.TryGetProperty("invitePort", out var pEl) ? pEl.GetInt32() : ProtocolConstants.FastPairPort;
                        var isHost = root.TryGetProperty("isGroupHost", out var ghEl) && ghEl.GetBoolean();
                        NearbyPhones[phoneIp] = new NearbyPhoneDto(id, name, phoneIp, invitePort, isHost, DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
                        appState.Update(s => s.NearbyPhones = NearbyPhones.Values.OrderBy(p => p.name).ToList());
                    }
                }
                catch { }
            }
        });

        // Prune stale nearby Android phones every 2s
        _ = Task.Run(async () =>
        {
            while (true)
            {
                await Task.Delay(2000);
                var now = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
                var removedAny = false;
                foreach (var kv in NearbyPhones)
                {
                    if (now - kv.Value.lastSeenUtcMs > 5000)
                    {
                        if (NearbyPhones.TryRemove(kv.Key, out _)) removedAny = true;
                    }
                }
                if (removedAny)
                {
                    appState.Update(s => s.NearbyPhones = NearbyPhones.Values.OrderBy(p => p.name).ToList());
                }
            }
        });

        // Shared UDP socket for fan-out audio & clock sync across ALL connected phones
        using var sharedUdp = new UdpClient(ProtocolConstants.UdpPort);
        _ = Task.Run(async () =>
        {
            while (true)
            {
                try
                {
                    var res = await sharedUdp.ReceiveAsync();
                    if (res.Buffer.Length < ProtocolConstants.HeaderSize) continue;
                    var hdr = res.Buffer.AsSpan(0, ProtocolConstants.HeaderSize);
                    var payload = res.Buffer.AsSpan(ProtocolConstants.HeaderSize);
                    var remoteUdpAddr = NormalizeIp(res.RemoteEndPoint.Address);
                    foreach (var peer in ActivePhones.Values.Where(p => p.RemoteIp.Equals(remoteUdpAddr)))
                    {
                        try
                        {
                            var plain = peer.Crypto.DecryptPayload(ProtocolConstants.DirAndroidToDesktop, hdr, payload, out var ptype, out _, out _);
                            HandleDecodedPacket(peer, ptype, plain, res.RemoteEndPoint, sharedUdp, defaultRender, appState, ApplyWindowsVolume);
                            break;
                        }
                        catch { }
                    }
                }
                catch { }
            }
        });

        // Fast UDP LAN Discovery Beacon across ALL active Wi-Fi/LAN subnet broadcasts (every 450ms on port 52413)
        _ = Task.Run(async () =>
        {
            using var beacon = new UdpClient { EnableBroadcast = true };
            while (true)
            {
                try
                {
                    if (appState.IsGroupHostEnabled)
                    {
                        foreach (var (ipStr, bcastIp) in GetLanSubnetBroadcasts())
                        {
                            var json = JsonSerializer.Serialize(new
                            {
                                magic = "FST1_BEACON",
                                id = $"win-{ipStr}-{ProtocolConstants.ControlPort}",
                                name = hostName,
                                host = ipStr,
                                controlPort = ProtocolConstants.ControlPort,
                                udpPort = ProtocolConstants.UdpPort,
                                os = "Windows (WASAPI)",
                                isGroupHost = true,
                                peerCount = ActivePhones.Count,
                                oneClickPair = appState.OneClickPairEnabled
                            });
                            var bytes = Encoding.UTF8.GetBytes(json);
                            await beacon.SendAsync(bytes, bytes.Length, new IPEndPoint(bcastIp, ProtocolConstants.FastBeaconPort));
                        }
                    }
                }
                catch { }
                await Task.Delay(450);
            }
        });

        // Continuous shared WASAPI Loopback + Optional Mic Mix fan-out to ALL connected phones
        StartSharedAudioFanOut(defaultRender, appState, sharedUdp);

        Console.WriteLine("====================================================");
        Console.WriteLine("Fam Sound Tracker — Multi-Phone Windows Companion");
        Console.WriteLine($"Browser App  : {webDashboard.BaseUrl}");
        Console.WriteLine($"Audio Server : {lanIp}:{ProtocolConstants.ControlPort} (UDP {ProtocolConstants.UdpPort})");
        Console.WriteLine($"Pairing Code : {appState.PairingCode}");
        Console.WriteLine("====================================================");
        PrintQrToConsole(appState.PairingUri);

        var listener = new TcpListener(IPAddress.Any, ProtocolConstants.ControlPort);
        listener.Start();

        while (true)
        {
            var client = await listener.AcceptTcpClientAsync();
            _ = Task.Run(() => HandleClientAsync(client, appState, defaultRender, sharedUdp, ApplyWindowsVolume, SyncStatePeers));
        }
    }

    private static void StartSharedAudioFanOut(MMDevice renderDevice, CompanionAppState appState, UdpClient sharedUdp)
    {
        var loopback = new WasapiLoopbackCapture(renderDevice);
        var targetFormat = new WaveFormat(48000, 16, 2);
        var pcmAccum = new List<byte>(ProtocolConstants.FrameBytes * 4);
        var capturePipe = new BufferedWaveProvider(loopback.WaveFormat) { DiscardOnBufferOverflow = true };
        var resampler = new MediaFoundationResampler(capturePipe, targetFormat) { ResamplerQuality = 60 };
        var readBuf = new byte[ProtocolConstants.FrameBytes];

        WasapiCapture? micCapture = null;
        BufferedWaveProvider? micPipe = null;
        MediaFoundationResampler? micResampler = null;
        var micReadBuf = new byte[ProtocolConstants.FrameBytes];
        try
        {
            using var micEnum = new MMDeviceEnumerator();
            var micDevice = micEnum.GetDefaultAudioEndpoint(DataFlow.Capture, Role.Communications);
            micCapture = new WasapiCapture(micDevice);
            micPipe = new BufferedWaveProvider(micCapture.WaveFormat) { DiscardOnBufferOverflow = true };
            micResampler = new MediaFoundationResampler(micPipe, targetFormat) { ResamplerQuality = 60 };
            micCapture.DataAvailable += (_, me) =>
            {
                if (appState.MicEnabled && !appState.IsPaused && ActivePhones.Count > 0 && me.BytesRecorded > 0)
                {
                    micPipe.AddSamples(me.Buffer, 0, me.BytesRecorded);
                }
            };
            micCapture.StartRecording();
        }
        catch { }

        loopback.DataAvailable += (_, e) =>
        {
            try
            {
                if (ActivePhones.IsEmpty || appState.IsPaused || (!appState.SystemAudioEnabled && !appState.MicEnabled) || e.BytesRecorded <= 0)
                {
                    appState.Update(s => s.AudioLevel = 0f);
                    return;
                }

            if (appState.SystemAudioEnabled)
            {
                capturePipe.AddSamples(e.Buffer, 0, e.BytesRecorded);
            }
            else
            {
                Array.Clear(e.Buffer, 0, e.BytesRecorded);
                capturePipe.AddSamples(e.Buffer, 0, e.BytesRecorded);
            }

            int read;
            while ((read = resampler.Read(readBuf, 0, readBuf.Length)) > 0)
            {
                for (int i = 0; i < read; i++) pcmAccum.Add(readBuf[i]);
                while (pcmAccum.Count >= ProtocolConstants.FrameBytes)
                {
                    var frame = pcmAccum.GetRange(0, ProtocolConstants.FrameBytes).ToArray();
                    pcmAccum.RemoveRange(0, ProtocolConstants.FrameBytes);

                    if (appState.MicEnabled && micResampler != null && micPipe != null && micPipe.BufferedBytes >= ProtocolConstants.FrameBytes)
                    {
                        int micRead = micResampler.Read(micReadBuf, 0, ProtocolConstants.FrameBytes);
                        if (micRead == ProtocolConstants.FrameBytes)
                        {
                            MixPcm16InPlace(frame, micReadBuf, appState.MicGain);
                        }
                    }

                    float rms = ComputeRms(frame);
                    var seq = Interlocked.Increment(ref _audioSeq);
                    var tsUs = MonotonicUs();

                    foreach (var peer in ActivePhones.Values)
                    {
                        try
                        {
                            var pkt = peer.Crypto.EncryptPacket(
                                ProtocolConstants.DirDesktopToAndroid,
                                ProtocolConstants.TypeAudioDownlink,
                                ProtocolConstants.FlagStereo,
                                seq,
                                tsUs,
                                frame
                            );
                            if (peer.UseTcpAudio)
                            {
                                peer.SendLock.Wait();
                                try { peer.Stream.Write(pkt, 0, pkt.Length); } finally { peer.SendLock.Release(); }
                            }
                            else
                            {
                                lock (UdpSendLock)
                                {
                                    sharedUdp.Send(pkt, pkt.Length, new IPEndPoint(peer.RemoteIp, peer.ClientUdpPort));
                                }
                            }
                        }
                        catch { }
                    }

                    appState.Update(s =>
                    {
                        s.PacketsSent = seq;
                        s.AudioLevel = rms;
                    });
                }
            }
            }
            catch { }
        };
        loopback.StartRecording();
    }

    private static async Task HandleClientAsync(
        TcpClient tcpClient,
        CompanionAppState appState,
        MMDevice renderDevice,
        UdpClient sharedUdp,
        Action<float?, bool?> applyVolume,
        Action syncStatePeers)
    {
        tcpClient.NoDelay = true;
        var remoteIp = NormalizeIp(((IPEndPoint)tcpClient.Client.RemoteEndPoint!).Address);
        string? peerId = null;

        try
        {
            var stream = tcpClient.GetStream();
            using var localEcdh = ECDiffieHellman.Create(ECCurve.NamedCurves.nistP256);

            var helloDoc = JsonDocument.Parse(await ReadJsonFrameAsync(stream));
            var frameType = helloDoc.RootElement.TryGetProperty("type", out var tProp) ? tProp.GetString() : "HELLO";
            if (string.Equals(frameType, "FAST_PAIR_REQ", StringComparison.Ordinal))
            {
                var isUsbLoopback = IPAddress.IsLoopback(remoteIp) ||
                                    (remoteIp.IsIPv4MappedToIPv6 && IPAddress.IsLoopback(remoteIp.MapToIPv4()));
                var allowed = appState.IsGroupHostEnabled && (appState.OneClickPairEnabled || isUsbLoopback);
                var grantJson = JsonSerializer.Serialize(new
                {
                    type = "FAST_PAIR_GRANT",
                    ok = allowed,
                    hostName = appState.HostName,
                    serverOs = "Windows (WASAPI)",
                    controlPort = ProtocolConstants.ControlPort,
                    udpPort = ProtocolConstants.UdpPort,
                    pairingCode = allowed ? appState.PairingCode : "",
                    message = allowed ? "Fast Pair granted" : "1-Click Pair is disabled on Windows"
                });
                await WriteJsonFrameAsync(stream, grantJson);
                tcpClient.Close();
                return;
            }

            var androidName = helloDoc.RootElement.TryGetProperty("deviceName", out var dn) ? dn.GetString() ?? "Android" : "Android";
            var peerPubBytes = Convert.FromBase64String(helloDoc.RootElement.GetProperty("publicKeyB64").GetString()!);
            var clientUdpPort = helloDoc.RootElement.GetProperty("udpListenPort").GetInt32();
            var useTcpAudio = helloDoc.RootElement.GetProperty("useTcpAudio").GetBoolean() || clientUdpPort == 0;

            var salt = RandomNumberGenerator.GetBytes(16);
            var sessionId = Guid.NewGuid().ToString();
            var challengeJson = JsonSerializer.Serialize(new
            {
                type = "CHALLENGE",
                sessionId,
                serverName = appState.HostName,
                serverOs = "Windows (WASAPI)",
                publicKeyB64 = Convert.ToBase64String(localEcdh.ExportSubjectPublicKeyInfo()),
                saltB64 = Convert.ToBase64String(salt),
                udpPort = ProtocolConstants.UdpPort
            });
            await WriteJsonFrameAsync(stream, challengeJson);

            var session = CryptoSession.Derive(localEcdh, peerPubBytes, appState.PairingCode, salt);
            var proofDoc = JsonDocument.Parse(await ReadJsonFrameAsync(stream));
            var clientProof = Convert.FromBase64String(proofDoc.RootElement.GetProperty("proofB64").GetString()!);

            if (!session.VerifyAuthTag($"client-auth:{sessionId}", clientProof))
            {
                await WriteJsonFrameAsync(stream, JsonSerializer.Serialize(new { type = "AUTH_RESULT", ok = false, message = "Invalid pairing code" }));
                session.Dispose();
                tcpClient.Close();
                return;
            }

            var serverProof = Convert.ToBase64String(session.ComputeAuthTag($"server-auth:{sessionId}"));
            await WriteJsonFrameAsync(stream, JsonSerializer.Serialize(new { type = "AUTH_RESULT", ok = true, serverProofB64 = serverProof, message = "Authenticated" }));

            peerId = sessionId;
            var peer = new ConnectedPhoneSession
            {
                Id = sessionId,
                Name = androidName,
                TcpClient = tcpClient,
                Stream = stream,
                RemoteIp = remoteIp,
                ClientUdpPort = clientUdpPort,
                UseTcpAudio = useTcpAudio,
                Crypto = session
            };
            ActivePhones[sessionId] = peer;
            syncStatePeers();
            Console.WriteLine($"[Paired] {androidName} ({remoteIp}) — Total active phones: {ActivePhones.Count}");

            var hdrBuf = new byte[ProtocolConstants.HeaderSize];
            while (tcpClient.Connected)
            {
                await ReadExactAsync(stream, hdrBuf);
                var plen = BinaryPrimitives.ReadUInt16BigEndian(hdrBuf.AsSpan(22, 2));
                var payload = new byte[plen];
                await ReadExactAsync(stream, payload);
                var plain = session.DecryptPayload(ProtocolConstants.DirAndroidToDesktop, hdrBuf, payload, out var ptype, out _, out _);
                HandleDecodedPacket(peer, ptype, plain, null, sharedUdp, renderDevice, appState, applyVolume);
            }
        }
        catch (Exception ex)
        {
            Console.WriteLine($"[Session] Closed ({remoteIp}): {ex.Message}");
        }
        finally
        {
            if (peerId != null && ActivePhones.TryRemove(peerId, out var removed))
            {
                removed.Dispose();
                syncStatePeers();
            }
        }
    }

    private static void HandleDecodedPacket(
        ConnectedPhoneSession peer,
        byte ptype,
        ReadOnlySpan<byte> plain,
        IPEndPoint? udpReplyTarget,
        UdpClient sharedUdp,
        MMDevice renderDevice,
        CompanionAppState appState,
        Action<float?, bool?> applyVolume)
    {
        if (ptype == ProtocolConstants.TypeClockSyncReq && plain.Length >= 8)
        {
            var t2 = MonotonicUs();
            var t1 = BinaryPrimitives.ReadInt64BigEndian(plain[..8]);
            var t3 = MonotonicUs();
            var resp = new byte[24];
            BinaryPrimitives.WriteInt64BigEndian(resp.AsSpan(0, 8), t1);
            BinaryPrimitives.WriteInt64BigEndian(resp.AsSpan(8, 8), t2);
            BinaryPrimitives.WriteInt64BigEndian(resp.AsSpan(16, 8), t3);
            var seq = Interlocked.Increment(ref _syncSeq);
            var pkt = peer.Crypto.EncryptPacket(ProtocolConstants.DirDesktopToAndroid, ProtocolConstants.TypeClockSyncResp, 0, seq, t3, resp);
            if (udpReplyTarget != null) { lock (UdpSendLock) { sharedUdp.Send(pkt, pkt.Length, udpReplyTarget); } }
            else { peer.SendLock.Wait(); try { peer.Stream.Write(pkt, 0, pkt.Length); } finally { peer.SendLock.Release(); } }
        }
        else if (ptype == ProtocolConstants.TypeControlJson)
        {
            try
            {
                using var doc = JsonDocument.Parse(plain.ToArray());
                if (!doc.RootElement.TryGetProperty("command", out var cmdProp)) return;
                var cmd = cmdProp.GetString();
                switch (cmd)
                {
                    case "SET_VOLUME":
                        float? vol = doc.RootElement.TryGetProperty("laptopVolume", out var volProp) && volProp.ValueKind == JsonValueKind.Number ? volProp.GetSingle() : null;
                        bool? mute = doc.RootElement.TryGetProperty("laptopMuted", out var muteProp) && (muteProp.ValueKind == JsonValueKind.True || muteProp.ValueKind == JsonValueKind.False) ? muteProp.GetBoolean() : null;
                        applyVolume(vol, mute);
                        break;
                    case "STREAM_PAUSE":
                        appState.Update(s => s.IsPaused = true);
                        break;
                    case "STREAM_RESUME":
                        appState.Update(s => s.IsPaused = false);
                        break;
                    case "SET_SOURCES":
                        appState.Update(s =>
                        {
                            if (doc.RootElement.TryGetProperty("laptopSystemAudio", out var sysProp)) s.SystemAudioEnabled = sysProp.GetBoolean();
                            if (doc.RootElement.TryGetProperty("laptopMicEnabled", out var micProp)) s.MicEnabled = micProp.GetBoolean();
                            if (doc.RootElement.TryGetProperty("laptopMicGain", out var gainProp) && gainProp.ValueKind == JsonValueKind.Number) s.MicGain = gainProp.GetSingle();
                        });
                        break;
                }
            }
            catch { }
        }
    }

    private static void MixPcm16InPlace(byte[] dst, byte[] micPcm, float micGain)
    {
        for (int i = 0; i + 1 < dst.Length && i + 1 < micPcm.Length; i += 2)
        {
            short baseSample = (short)(dst[i] | (dst[i + 1] << 8));
            short micSample = (short)(micPcm[i] | (micPcm[i + 1] << 8));
            int mixed = baseSample + (int)(micSample * micGain);
            short clamped = (short)Math.Clamp(mixed, short.MinValue, short.MaxValue);
            dst[i] = (byte)(clamped & 0xFF);
            dst[i + 1] = (byte)((clamped >> 8) & 0xFF);
        }
    }

    private static float ComputeRms(byte[] pcm16)
    {
        double sum = 0;
        int samples = pcm16.Length / 2;
        for (int i = 0; i + 1 < pcm16.Length; i += 2)
        {
            short s = (short)(pcm16[i] | (pcm16[i + 1] << 8));
            double norm = s / 32768.0;
            sum += norm * norm;
        }
        return samples > 0 ? (float)Math.Sqrt(sum / samples) : 0f;
    }

    private static async Task<string> ReadJsonFrameAsync(NetworkStream s)
    {
        var lenBuf = new byte[4];
        await ReadExactAsync(s, lenBuf);
        var len = BinaryPrimitives.ReadInt32BigEndian(lenBuf);
        if (len <= 0 || len > 65536)
        {
            throw new InvalidDataException($"Invalid JSON frame length: {len}");
        }
        var buf = new byte[len];
        await ReadExactAsync(s, buf);
        return Encoding.UTF8.GetString(buf);
    }

    private static IPAddress NormalizeIp(IPAddress ip) =>
        ip.IsIPv4MappedToIPv6 ? ip.MapToIPv4() : ip;

    private static async Task WriteJsonFrameAsync(NetworkStream s, string json)
    {
        var bytes = Encoding.UTF8.GetBytes(json);
        var lenBuf = new byte[4];
        BinaryPrimitives.WriteInt32BigEndian(lenBuf, bytes.Length);
        await s.WriteAsync(lenBuf);
        await s.WriteAsync(bytes);
        await s.FlushAsync();
    }

    private static async Task ReadExactAsync(NetworkStream s, byte[] buf)
    {
        int read = 0;
        while (read < buf.Length)
        {
            int n = await s.ReadAsync(buf.AsMemory(read, buf.Length - read));
            if (n == 0) throw new EndOfStreamException();
            read += n;
        }
    }

    private static List<(string ip, IPAddress broadcast)> GetLanSubnetBroadcasts()
    {
        var results = new List<(string ip, IPAddress broadcast)>();
        try
        {
            foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
            {
                if (ni.OperationalStatus != OperationalStatus.Up ||
                    ni.NetworkInterfaceType == NetworkInterfaceType.Loopback ||
                    ni.NetworkInterfaceType == NetworkInterfaceType.Tunnel) continue;

                foreach (var ua in ni.GetIPProperties().UnicastAddresses)
                {
                    if (ua.Address.AddressFamily != AddressFamily.InterNetwork || IPAddress.IsLoopback(ua.Address)) continue;
                    var ipBytes = ua.Address.GetAddressBytes();
                    var maskBytes = ua.IPv4Mask?.GetAddressBytes();
                    if (maskBytes != null && maskBytes.Length == 4)
                    {
                        var bcast = new byte[4];
                        for (int i = 0; i < 4; i++) bcast[i] = (byte)(ipBytes[i] | ~maskBytes[i]);
                        results.Add((ua.Address.ToString(), new IPAddress(bcast)));
                    }
                    else
                    {
                        results.Add((ua.Address.ToString(), IPAddress.Broadcast));
                    }
                }
            }
        }
        catch { }

        if (results.Count == 0)
        {
            results.Add((GetLanIpAddress(), IPAddress.Broadcast));
        }
        else
        {
            results.Add((results[0].ip, IPAddress.Broadcast));
        }
        return results;
    }

    private static string? PickHostIpForTarget(string targetIp)
    {
        if (!IPAddress.TryParse(targetIp, out var target)) return null;
        var targetBytes = target.GetAddressBytes();
        foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (ni.OperationalStatus != OperationalStatus.Up || ni.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
            foreach (var ua in ni.GetIPProperties().UnicastAddresses)
            {
                if (ua.Address.AddressFamily != AddressFamily.InterNetwork) continue;
                var mask = ua.IPv4Mask?.GetAddressBytes();
                var local = ua.Address.GetAddressBytes();
                if (mask == null || mask.Length != 4) continue;
                bool sameSubnet = true;
                for (int i = 0; i < 4; i++)
                {
                    if ((local[i] & mask[i]) != (targetBytes[i] & mask[i])) { sameSubnet = false; break; }
                }
                if (sameSubnet) return ua.Address.ToString();
            }
        }
        return null;
    }

    private static string GetLanIpAddress()
    {
        try
        {
            var preferred = NetworkInterface.GetAllNetworkInterfaces()
                .Where(ni => ni.OperationalStatus == OperationalStatus.Up &&
                             (ni.NetworkInterfaceType == NetworkInterfaceType.Wireless80211 ||
                              ni.NetworkInterfaceType == NetworkInterfaceType.Ethernet))
                .SelectMany(ni => ni.GetIPProperties().UnicastAddresses)
                .FirstOrDefault(ua => ua.Address.AddressFamily == AddressFamily.InterNetwork && !IPAddress.IsLoopback(ua.Address));
            if (preferred != null) return preferred.Address.ToString();
        }
        catch { }

        try
        {
            using var s = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, 0);
            s.Connect("8.8.8.8", 65530);
            return ((IPEndPoint)s.LocalEndPoint!).Address.ToString();
        }
        catch
        {
            return "127.0.0.1";
        }
    }

    private static async Task SyncUsbAdbBridgeAsync(CompanionAppState appState)
    {
        try
        {
            var adbExe = FindAdbExecutable();
            if (adbExe == null)
            {
                appState.Update(s =>
                {
                    s.UsbBridgeActive = false;
                    s.UsbDeviceCount = 0;
                    s.UsbBridgeStatus = "Install Android Platform Tools (adb.exe) on PATH for USB Auto-Pair";
                });
                return;
            }

            var (code, devicesOut) = await RunProcessCaptureAsync(adbExe, "devices");
            if (code != 0)
            {
                appState.Update(s =>
                {
                    s.UsbBridgeActive = false;
                    s.UsbDeviceCount = 0;
                    s.UsbBridgeStatus = "ADB daemon unavailable";
                });
                return;
            }

            var serials = devicesOut
                .Split(new[] { '\r', '\n' }, StringSplitOptions.RemoveEmptyEntries)
                .Skip(1)
                .Select(line => line.Trim().Split(new[] { ' ', '\t' }, StringSplitOptions.RemoveEmptyEntries))
                .Where(parts => parts.Length >= 2 && string.Equals(parts[1], "device", StringComparison.OrdinalIgnoreCase))
                .Select(parts => parts[0])
                .ToList();

            if (serials.Count == 0)
            {
                appState.Update(s =>
                {
                    s.UsbBridgeActive = false;
                    s.UsbDeviceCount = 0;
                    s.UsbBridgeStatus = "No USB debugging phone plugged in (Wi-Fi ready)";
                });
                return;
            }

            int bridged = 0;
            foreach (var serial in serials)
            {
                var (revCode, _) = await RunProcessCaptureAsync(adbExe, $"-s \"{serial}\" reverse tcp:{ProtocolConstants.ControlPort} tcp:{ProtocolConstants.ControlPort}");
                if (revCode == 0) bridged++;
            }

            appState.Update(s =>
            {
                s.UsbBridgeActive = bridged > 0;
                s.UsbDeviceCount = bridged;
                s.UsbBridgeStatus = bridged > 0
                    ? $"USB Auto-Bridge active on {bridged} phone(s) (127.0.0.1:{ProtocolConstants.ControlPort})"
                    : "USB device found — awaiting USB debugging authorization";
            });
        }
        catch
        {
            appState.Update(s =>
            {
                s.UsbBridgeActive = false;
                s.UsbDeviceCount = 0;
                s.UsbBridgeStatus = "USB ADB bridge standby";
            });
        }
    }

    private static string? FindAdbExecutable()
    {
        var localSdkAdb = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "Android", "Sdk", "platform-tools", "adb.exe"
        );
        if (File.Exists(localSdkAdb)) return localSdkAdb;

        var pathEnv = Environment.GetEnvironmentVariable("PATH") ?? "";
        foreach (var dir in pathEnv.Split(Path.PathSeparator, StringSplitOptions.RemoveEmptyEntries))
        {
            var candidate = Path.Combine(dir.Trim(), OperatingSystem.IsWindows() ? "adb.exe" : "adb");
            if (File.Exists(candidate)) return candidate;
        }
        return null;
    }

    private static async Task<(int exitCode, string output)> RunProcessCaptureAsync(string fileName, string args)
    {
        using var proc = new Process
        {
            StartInfo = new ProcessStartInfo
            {
                FileName = fileName,
                Arguments = args,
                CreateNoWindow = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                UseShellExecute = false
            }
        };
        proc.Start();
        var stdout = await proc.StandardOutput.ReadToEndAsync();
        await proc.WaitForExitAsync();
        return (proc.ExitCode, stdout);
    }

    private static void PrintQrToConsole(string uri)
    {
        using var gen = new QRCodeGenerator();
        var data = gen.CreateQrCode(uri, QRCodeGenerator.ECCLevel.Q);
        var ascii = new AsciiQRCode(data);
        Console.WriteLine(ascii.GetGraphic(1));
    }
}
