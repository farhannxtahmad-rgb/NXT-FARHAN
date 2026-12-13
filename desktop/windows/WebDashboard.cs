using System.Diagnostics;
using System.Net;
using System.Text;
using System.Text.Json;
using QRCoder;

namespace FamSoundWindows;

internal sealed record ConnectedPhoneDto(string id, string name, string ip, string transport);
internal sealed record NearbyPhoneDto(string id, string name, string ip, int invitePort, bool isGroupHost, long lastSeenUtcMs);

internal sealed class CompanionAppState
{
    private readonly object _lock = new();

    public string HostIp { get; set; } = "127.0.0.1";
    public int ControlPort { get; set; } = ProtocolConstants.ControlPort;
    public int UdpPort { get; set; } = ProtocolConstants.UdpPort;
    public string PairingCode { get; set; } = "000000";
    public string HostName { get; set; } = "Windows PC";
    public bool IsGroupHostEnabled { get; set; } = true;
    public bool OneClickPairEnabled { get; set; } = true;
    public bool UsbBridgeActive { get; set; }
    public int UsbDeviceCount { get; set; }
    public string UsbBridgeStatus { get; set; } = "Scanning for USB ADB phones...";
    public string? ConnectedAndroidName { get; set; }
    public List<ConnectedPhoneDto> ConnectedPhones { get; set; } = new();
    public List<NearbyPhoneDto> NearbyPhones { get; set; } = new();
    public string ConnectionStatus { get; set; } = "Wi-Fi Group Active — Waiting for phones";
    public bool IsConnected { get; set; }
    public bool IsPaused { get; set; }
    public bool SystemAudioEnabled { get; set; } = true;
    public bool MicEnabled { get; set; }
    public float MicGain { get; set; } = 0.75f;
    public float LaptopVolume { get; set; } = 0.85f;
    public bool LaptopMuted { get; set; }
    public long PacketsSent { get; set; }
    public float AudioLevel { get; set; }

    public string PairingUri =>
        $"famsound://pair?host={Uri.EscapeDataString(HostIp)}&port={ControlPort}&udp={UdpPort}&code={PairingCode}&name={Uri.EscapeDataString(HostName)}";

    public string ToJson()
    {
        lock (_lock)
        {
            return JsonSerializer.Serialize(new
            {
                hostIp = HostIp,
                controlPort = ControlPort,
                udpPort = UdpPort,
                pairingCode = PairingCode,
                pairingUri = PairingUri,
                hostName = HostName,
                isGroupHostEnabled = IsGroupHostEnabled,
                oneClickPairEnabled = OneClickPairEnabled,
                usbBridgeActive = UsbBridgeActive,
                usbDeviceCount = UsbDeviceCount,
                usbBridgeStatus = UsbBridgeStatus,
                connectedAndroidName = ConnectedAndroidName,
                connectedPhones = ConnectedPhones,
                nearbyPhones = NearbyPhones,
                connectionStatus = ConnectionStatus,
                isConnected = IsConnected,
                isPaused = IsPaused,
                systemAudioEnabled = SystemAudioEnabled,
                micEnabled = MicEnabled,
                micGain = MicGain,
                laptopVolume = LaptopVolume,
                laptopMuted = LaptopMuted,
                packetsSent = PacketsSent,
                audioLevel = AudioLevel
            });
        }
    }

    public void Update(Action<CompanionAppState> mutate)
    {
        lock (_lock) { mutate(this); }
    }
}

internal sealed class WebDashboardServer : IDisposable
{
    private readonly HttpListener _listener = new();
    private readonly CompanionAppState _state;
    private readonly Action<float?, bool?> _onVolumeCommand;
    private readonly Action<bool, bool, float> _onSourcesCommand;
    private readonly Action<string, string?> _onStreamCommand;
    private readonly Func<string> _onRotateCode;
    private readonly Action<bool> _onToggleGroupHost;
    private readonly Action<string, int> _onFastPairInvite;
    private readonly Action<bool> _onToggleOneClickPair;
    private readonly Action _onFastPairAll;
    private readonly Action _onSyncUsb;
    private CancellationTokenSource? _cts;

    public string BaseUrl { get; }

    public WebDashboardServer(
        int port,
        CompanionAppState state,
        Action<float?, bool?> onVolumeCommand,
        Action<bool, bool, float> onSourcesCommand,
        Action<string, string?> onStreamCommand,
        Func<string> onRotateCode,
        Action<bool> onToggleGroupHost,
        Action<string, int> onFastPairInvite,
        Action<bool> onToggleOneClickPair,
        Action onFastPairAll,
        Action onSyncUsb)
    {
        BaseUrl = $"http://localhost:{port}/";
        _state = state;
        _onVolumeCommand = onVolumeCommand;
        _onSourcesCommand = onSourcesCommand;
        _onStreamCommand = onStreamCommand;
        _onRotateCode = onRotateCode;
        _onToggleGroupHost = onToggleGroupHost;
        _onFastPairInvite = onFastPairInvite;
        _onToggleOneClickPair = onToggleOneClickPair;
        _onFastPairAll = onFastPairAll;
        _onSyncUsb = onSyncUsb;
        _listener.Prefixes.Add(BaseUrl);
    }

    public void Start(bool openBrowser = true)
    {
        _cts = new CancellationTokenSource();
        _listener.Start();
        _ = Task.Run(() => AcceptLoopAsync(_cts.Token));

        if (openBrowser)
        {
            try
            {
                Process.Start(new ProcessStartInfo(BaseUrl) { UseShellExecute = true });
            }
            catch
            {
                // Non-fatal if shell launch is blocked
            }
        }
    }

    private async Task AcceptLoopAsync(CancellationToken ct)
    {
        while (!ct.IsCancellationRequested && _listener.IsListening)
        {
            try
            {
                var ctx = await _listener.GetContextAsync();
                _ = Task.Run(() => HandleRequestAsync(ctx), ct);
            }
            catch
            {
                if (ct.IsCancellationRequested) break;
            }
        }
    }

    private async Task HandleRequestAsync(HttpListenerContext ctx)
    {
        var path = ctx.Request.Url?.AbsolutePath ?? "/";
        var method = ctx.Request.HttpMethod;

        try
        {
            if (method == "OPTIONS")
            {
                await WriteResponseAsync(ctx, 204, "text/plain", "");
                return;
            }

            if (method == "GET" && path == "/")
            {
                await WriteResponseAsync(ctx, 200, "text/html; charset=utf-8", HtmlPage);
                return;
            }

            if (method == "GET" && path == "/api/status")
            {
                await WriteResponseAsync(ctx, 200, "application/json", _state.ToJson());
                return;
            }

            if (method == "GET" && path == "/api/qr.svg")
            {
                using var gen = new QRCodeGenerator();
                var data = gen.CreateQrCode(_state.PairingUri, QRCodeGenerator.ECCLevel.Q);
                var svg = new SvgQRCode(data).GetGraphic(6, "#EDE0FF", "#0D0A17", drawQuietZones: true);
                await WriteResponseAsync(ctx, 200, "image/svg+xml", svg);
                return;
            }

            if (method == "POST" && path == "/api/volume")
            {
                var doc = await ReadJsonBodyAsync(ctx);
                float? vol = doc.RootElement.TryGetProperty("volume", out var v) && v.ValueKind == JsonValueKind.Number ? v.GetSingle() : null;
                bool? muted = doc.RootElement.TryGetProperty("muted", out var m) && (m.ValueKind == JsonValueKind.True || m.ValueKind == JsonValueKind.False) ? m.GetBoolean() : null;
                _onVolumeCommand(vol, muted);
                await WriteResponseAsync(ctx, 200, "application/json", _state.ToJson());
                return;
            }

            if (method == "POST" && path == "/api/sources")
            {
                var doc = await ReadJsonBodyAsync(ctx);
                bool sysAudio = doc.RootElement.TryGetProperty("systemAudio", out var s) ? s.GetBoolean() : _state.SystemAudioEnabled;
                bool micEnabled = doc.RootElement.TryGetProperty("micEnabled", out var me) ? me.GetBoolean() : _state.MicEnabled;
                float micGain = doc.RootElement.TryGetProperty("micGain", out var mg) ? mg.GetSingle() : _state.MicGain;
                _onSourcesCommand(sysAudio, micEnabled, micGain);
                await WriteResponseAsync(ctx, 200, "application/json", _state.ToJson());
                return;
            }

            if (method == "POST" && path == "/api/stream")
            {
                var doc = await ReadJsonBodyAsync(ctx);
                var action = doc.RootElement.GetProperty("action").GetString() ?? "";
                var peerId = doc.RootElement.TryGetProperty("peerId", out var p) ? p.GetString() : null;
                _onStreamCommand(action, peerId);
                await WriteResponseAsync(ctx, 200, "application/json", _state.ToJson());
                return;
            }

            if (method == "POST" && path == "/api/rotate-code")
            {
                _onRotateCode();
                await WriteResponseAsync(ctx, 200, "application/json", _state.ToJson());
                return;
            }

            if (method == "POST" && path == "/api/group-host")
            {
                var doc = await ReadJsonBodyAsync(ctx);
                bool enabled = doc.RootElement.TryGetProperty("enabled", out var en) ? en.GetBoolean() : !_state.IsGroupHostEnabled;
                _onToggleGroupHost(enabled);
                await WriteResponseAsync(ctx, 200, "application/json", _state.ToJson());
                return;
            }

            if (method == "POST" && path == "/api/fast-pair")
            {
                var doc = await ReadJsonBodyAsync(ctx);
                var phoneIp = doc.RootElement.TryGetProperty("phoneIp", out var ipEl) ? ipEl.GetString() ?? "" : "";
                var invitePort = doc.RootElement.TryGetProperty("invitePort", out var portEl) && portEl.ValueKind == JsonValueKind.Number
                    ? portEl.GetInt32()
                    : ProtocolConstants.FastPairPort;
                if (!string.IsNullOrWhiteSpace(phoneIp))
                {
                    _onFastPairInvite(phoneIp, invitePort);
                }
                await WriteResponseAsync(ctx, 200, "application/json", _state.ToJson());
                return;
            }

            if (method == "POST" && path == "/api/one-click-pair")
            {
                var doc = await ReadJsonBodyAsync(ctx);
                bool enabled = doc.RootElement.TryGetProperty("enabled", out var en) ? en.GetBoolean() : !_state.OneClickPairEnabled;
                _onToggleOneClickPair(enabled);
                await WriteResponseAsync(ctx, 200, "application/json", _state.ToJson());
                return;
            }

            if (method == "POST" && path == "/api/fast-pair-all")
            {
                _onFastPairAll();
                await WriteResponseAsync(ctx, 200, "application/json", _state.ToJson());
                return;
            }

            if (method == "POST" && path == "/api/usb-sync")
            {
                _onSyncUsb();
                await WriteResponseAsync(ctx, 200, "application/json", _state.ToJson());
                return;
            }

            await WriteResponseAsync(ctx, 404, "application/json", "{\"error\":\"Not found\"}");
        }
        catch (Exception ex)
        {
            await WriteResponseAsync(ctx, 500, "application/json", JsonSerializer.Serialize(new { error = ex.Message }));
        }
    }

    private static async Task<JsonDocument> ReadJsonBodyAsync(HttpListenerContext ctx)
    {
        using var reader = new StreamReader(ctx.Request.InputStream, Encoding.UTF8);
        var body = await reader.ReadToEndAsync();
        return JsonDocument.Parse(string.IsNullOrWhiteSpace(body) ? "{}" : body);
    }

    private static async Task WriteResponseAsync(HttpListenerContext ctx, int status, string contentType, string body)
    {
        var bytes = Encoding.UTF8.GetBytes(body);
        ctx.Response.StatusCode = status;
        ctx.Response.ContentType = contentType;
        ctx.Response.ContentLength64 = bytes.Length;
        ctx.Response.Headers.Add("Cache-Control", "no-store");
        ctx.Response.Headers.Add("Access-Control-Allow-Origin", "*");
        ctx.Response.Headers.Add("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        ctx.Response.Headers.Add("Access-Control-Allow-Headers", "Content-Type");
        await ctx.Response.OutputStream.WriteAsync(bytes);
        ctx.Response.OutputStream.Close();
    }

    public void Dispose()
    {
        _cts?.Cancel();
        if (_listener.IsListening) _listener.Stop();
        _listener.Close();
    }

    private const string HtmlPage = """
<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>Fam Sound Tracker — Windows Wi-Fi Speaker Group</title>
  <style>
    :root {
      --bg: #06050B; --surface: #0D0A17; --card: #151026; --elevated: #1F1738;
      --border: #342256; --neon: #B84DFF; --violet: #D580FF; --text: #EDE0FF;
      --muted: #A899C4; --cyan: #22D3EE; --emerald: #34D399; --crimson: #FF4D6D;
    }
    * { box-sizing: border-box; margin: 0; padding: 0; }
    body {
      font-family: "Segoe UI", system-ui, -apple-system, sans-serif;
      background: radial-gradient(circle at 15% 10%, #251342 0%, var(--bg) 52%);
      color: var(--text); min-height: 100vh; padding: 24px;
    }
    .container { max-width: 1080px; margin: 0 auto; display: flex; flex-direction: column; gap: 18px; }
    .topbar {
      display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 14px;
      padding: 16px 20px; border-radius: 22px; background: var(--surface); border: 1px solid var(--border);
    }
    .brand { display: flex; align-items: center; gap: 14px; }
    .logo {
      width: 48px; height: 48px; border-radius: 50%;
      background: radial-gradient(circle, rgba(184,77,255,.35), rgba(58,20,107,.2));
      border: 2px solid var(--neon); display: grid; place-items: center;
      box-shadow: 0 0 22px rgba(184,77,255,.45);
    }
    .badge {
      display: inline-flex; align-items: center; gap: 8px; padding: 8px 14px;
      border-radius: 999px; font-size: 13px; font-weight: 600;
      border: 1px solid var(--border); background: var(--elevated);
    }
    .dot { width: 9px; height: 9px; border-radius: 50%; background: var(--neon); }
    .dot.live { background: var(--emerald); box-shadow: 0 0 10px var(--emerald); }
    .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(320px, 1fr)); gap: 18px; }
    .card {
      background: var(--card); border: 1px solid var(--border); border-radius: 22px;
      padding: 20px; display: flex; flex-direction: column; gap: 14px;
    }
    .card.highlight { border-color: rgba(34,211,238,.7); }
    .card h2 { font-size: 16px; font-weight: 600; display: flex; justify-content: space-between; align-items: center; gap: 10px; }
    .mono { font-family: "Cascadia Code", Consolas, monospace; }
    .pairing-box { display: flex; gap: 18px; align-items: center; flex-wrap: wrap; }
    .qr-wrap { width: 148px; height: 148px; border-radius: 16px; overflow: hidden; border: 1px solid var(--border); background: var(--surface); }
    .qr-wrap img { width: 100%; height: 100%; display: block; }
    .code-pill {
      font-size: 28px; font-weight: 700; letter-spacing: 6px; color: var(--violet);
      background: var(--elevated); border: 1px solid var(--neon); border-radius: 14px;
      padding: 8px 14px; display: inline-block; margin: 6px 0;
    }
    .meta { font-size: 13px; color: var(--muted); line-height: 1.5; }
    .meta code { color: var(--cyan); background: rgba(34,211,238,.1); padding: 2px 6px; border-radius: 6px; }
    .wave {
      height: 82px; border-radius: 16px; background: linear-gradient(180deg, var(--elevated), var(--bg));
      border: 1px solid var(--border); display: flex; align-items: center; gap: 6px; padding: 12px 16px;
    }
    .bar { flex: 1; min-height: 10%; border-radius: 99px; background: linear-gradient(180deg, var(--cyan), var(--neon)); transition: height 90ms ease; }
    .row { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
    .btn {
      border: 1px solid var(--border); background: var(--elevated); color: var(--text);
      padding: 9px 14px; border-radius: 12px; font-weight: 600; font-size: 13px; cursor: pointer;
    }
    .btn.primary { background: var(--neon); color: #140524; border-color: var(--neon); }
    .btn.cyan { background: var(--cyan); color: #051B24; border-color: var(--cyan); }
    .btn.danger { border-color: rgba(255,77,109,.65); color: var(--crimson); }
    .peer-list { display: flex; flex-direction: column; gap: 8px; }
    .peer-item {
      display: flex; align-items: center; justify-content: space-between; gap: 10px; padding: 10px 12px;
      border-radius: 12px; background: var(--surface); border: 1px solid var(--border);
    }
    .divider { height: 1px; background: var(--border); margin: 2px 0; }
    input[type=range] { width: 100%; accent-color: var(--neon); cursor: pointer; }
    .toggle {
      display: flex; align-items: center; justify-content: space-between;
      padding: 10px 12px; border-radius: 14px; background: var(--surface); border: 1px solid var(--border);
    }
    .switch { width: 22px; height: 22px; accent-color: var(--cyan); cursor: pointer; }
  </style>
</head>
<body>
  <div class="container">
    <header class="topbar">
      <div class="brand">
        <div class="logo">
          <svg width="24" height="24" viewBox="0 0 24 24" fill="none">
            <rect x="2" y="9" width="2.6" height="6" rx="1.3" fill="#D580FF"/>
            <rect x="6.5" y="5" width="2.6" height="14" rx="1.3" fill="#B84DFF"/>
            <rect x="11" y="2.5" width="2.6" height="19" rx="1.3" fill="#22D3EE"/>
            <rect x="15.5" y="5" width="2.6" height="14" rx="1.3" fill="#B84DFF"/>
            <rect x="20" y="9" width="2.6" height="6" rx="1.3" fill="#D580FF"/>
          </svg>
        </div>
        <div>
          <h1 style="font-size:20px">Fam Sound Tracker</h1>
          <p class="meta">Laptop-to-Phone Wi-Fi Group Host • Windows WASAPI</p>
        </div>
      </div>
      <div class="badge"><span id="statusDot" class="dot"></span><span id="statusText">Starting...</span></div>
    </header>

    <div class="grid">
      <section id="groupCard" class="card highlight">
        <h2>
          <span>Host Multi-Phone Wi-Fi Group</span>
          <label class="row" style="font-size:13px;color:var(--cyan);cursor:pointer;">
            <span id="groupHostLabel">Active</span>
            <input id="groupHostToggle" type="checkbox" class="switch" checked onchange="toggleGroupHost(this.checked)" />
          </label>
        </h2>
        <div id="groupBody" style="display:flex;flex-direction:column;gap:12px;">
          <div class="pairing-box">
            <div class="qr-wrap"><img id="qrImg" src="/api/qr.svg" alt="Pairing QR Code" /></div>
            <div style="flex:1;min-width:180px;">
              <div class="meta">6-Digit Group Pairing Code</div>
              <div id="pairCode" class="code-pill mono">------</div>
              <div class="meta">
                LAN IP: <code id="lanIp" class="mono">--</code> • Port: <code id="ctrlPort" class="mono">52410</code>
              </div>
              <div style="margin-top:8px;">
                <button class="btn" onclick="rotateCode()">New Code</button>
              </div>
            </div>
          </div>

          <div class="divider"></div>
          <div class="toggle">
            <div>
              <div style="font-weight:600;color:var(--cyan)">1-Click Pair &amp; Auto-Pair (Wi-Fi + USB)</div>
              <div class="meta">Allow phones to connect with 1 click or automatically without typing the PIN</div>
            </div>
            <input id="oneClickToggle" type="checkbox" class="switch" checked onchange="toggleOneClickPair(this.checked)" />
          </div>

          <div class="peer-item">
            <div>
              <strong style="font-size:13px;">USB Auto-Bridge (<span id="usbStatusDot">Scanning</span>)</strong>
              <div id="usbBridgeText" class="meta">Scanning for USB ADB phones...</div>
            </div>
            <button class="btn" onclick="syncUsb()">Sync USB</button>
          </div>

          <div class="divider"></div>
          <div class="row">
            <strong style="font-size:14px;color:var(--cyan);">Nearby Android Phones (<span id="nearbyCount">0</span>)</strong>
            <button id="fastPairAllBtn" class="btn cyan" onclick="fastPairAll()">Fast Pair All</button>
          </div>
          <div id="nearbyList" class="peer-list">
            <div class="meta">Scanning Wi-Fi for Android phones...</div>
          </div>
        </div>
      </section>

      <section class="card">
        <h2><span>Joined Phone Speakers (<span id="peerCount">0</span>)</span><span class="mono" style="font-size:12px;color:var(--cyan)" id="pktSent">0 frames</span></h2>
        <div id="wave" class="wave"></div>
        <div id="peerList" class="peer-list"><div class="meta">Waiting for Android speakers...</div></div>
        <div class="row">
          <button id="pauseBtn" class="btn primary" style="flex:1" onclick="togglePause()">Pause All</button>
          <button class="btn danger" onclick="disconnectAll()">Disconnect All</button>
        </div>
      </section>
    </div>

    <div class="grid">
      <section class="card">
        <h2><span>Windows Speaker Volume</span><span id="volPct" class="mono" style="color:var(--violet)">85%</span></h2>
        <input id="volSlider" type="range" min="0" max="100" value="85" oninput="setVolume(this.value / 100, null)" />
        <div class="row">
          <button id="muteBtn" class="btn" style="flex:1" onclick="toggleMute()">Mute Windows Speakers</button>
          <button class="btn" onclick="setVolume(0.85, false)">Reset 85%</button>
        </div>
      </section>

      <section class="card">
        <h2><span>Capture Sources</span></h2>
        <div class="toggle">
          <div><div style="font-weight:600">Windows System Audio (WASAPI)</div><div class="meta">Broadcast laptop audio to all paired phones</div></div>
          <input id="sysToggle" type="checkbox" checked onchange="updateSources()" style="width:20px;height:20px;accent-color:var(--neon)" />
        </div>
        <div class="toggle">
          <div><div style="font-weight:600">Laptop Microphone Mix</div><div class="meta">Mix Windows microphone into speaker group</div></div>
          <input id="micToggle" type="checkbox" onchange="updateSources()" style="width:20px;height:20px;accent-color:var(--neon)" />
        </div>
        <div class="row">
          <span class="meta">Mic Gain: <strong id="micGainLabel" class="mono">75%</strong></span>
          <input id="micGain" type="range" min="0" max="150" value="75" style="max-width:65%" oninput="updateSources()" />
        </div>
      </section>
    </div>
  </div>

  <script>
    const waveEl = document.getElementById('wave');
    const bars = Array.from({length: 24}, () => { const d = document.createElement('div'); d.className = 'bar'; d.style.height = '14%'; waveEl.appendChild(d); return d; });
    let currentState = {}, lastCode = '', sentInvites = {};
    const esc = (v) => String(v ?? '').replace(/[&<>"']/g, ch => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[ch]));

    async function refresh() {
      try {
        const res = await fetch('/api/status');
        const s = await res.json();
        currentState = s;

        document.getElementById('groupHostToggle').checked = !!s.isGroupHostEnabled;
        document.getElementById('groupHostLabel').textContent = s.isGroupHostEnabled ? 'Broadcasting' : 'Off';
        document.getElementById('oneClickToggle').checked = !!s.oneClickPairEnabled;
        document.getElementById('usbStatusDot').textContent = s.usbBridgeActive ? (s.usbDeviceCount + ' Ready') : 'Idle';
        document.getElementById('usbStatusDot').style.color = s.usbBridgeActive ? 'var(--emerald)' : 'var(--muted)';
        document.getElementById('usbBridgeText').textContent = s.usbBridgeStatus || 'Scanning for USB ADB phones...';
        document.getElementById('groupBody').style.opacity = s.isGroupHostEnabled ? '1' : '0.45';
        document.getElementById('groupCard').className = 'card' + (s.isGroupHostEnabled ? ' highlight' : '');

        document.getElementById('pairCode').textContent = s.pairingCode;
        document.getElementById('lanIp').textContent = s.hostIp;
        document.getElementById('ctrlPort').textContent = s.controlPort;
        document.getElementById('statusText').textContent = s.connectionStatus;
        document.getElementById('statusDot').className = 'dot' + (s.isConnected ? ' live' : '');
        document.getElementById('pktSent').textContent = s.packetsSent.toLocaleString() + ' frames';
        document.getElementById('pauseBtn').textContent = s.isPaused ? 'Resume All' : 'Pause All';

        const phones = s.connectedPhones || [];
        const connectedIps = new Set(phones.map(p => p.ip));
        document.getElementById('peerCount').textContent = phones.length;
        const listEl = document.getElementById('peerList');
        listEl.innerHTML = phones.length === 0
          ? '<div class="meta">Waiting for Android speakers...</div>'
          : phones.map(p => `<div class="peer-item"><div><strong>${esc(p.name)}</strong><div class="meta">${esc(p.ip)} • ${esc(p.transport)}</div></div><button class="btn danger" onclick="disconnectOne('${esc(p.id)}')">Remove</button></div>`).join('');

        const nearby = s.nearbyPhones || [];
        document.getElementById('nearbyCount').textContent = nearby.length;
        const unpairedNearby = nearby.filter(n => !connectedIps.has(n.ip));
        document.getElementById('fastPairAllBtn').disabled = unpairedNearby.length === 0 || !s.isGroupHostEnabled;
        const nearbyEl = document.getElementById('nearbyList');
        nearbyEl.innerHTML = nearby.length === 0
          ? '<div class="meta">Open Connect Devices on any Android phone on Wi-Fi to see it here for 1-tap Fast Pair.</div>'
          : nearby.map(n => {
              const alreadyPaired = connectedIps.has(n.ip);
              const invitedRecently = sentInvites[n.ip] && (Date.now() - sentInvites[n.ip] < 8000);
              const btnText = alreadyPaired ? 'Paired' : (invitedRecently ? 'Invite Sent' : 'Fast Pair');
              const btnClass = alreadyPaired ? 'btn' : 'btn cyan';
              return `<div class="peer-item"><div><strong>${esc(n.name)}</strong><div class="meta">${esc(n.ip)} • Ready on Wi-Fi</div></div><button class="${btnClass}" ${alreadyPaired || !s.isGroupHostEnabled ? 'disabled' : ''} onclick="sendFastPair('${esc(n.ip)}', ${Number(n.invitePort) || 52414})">${btnText}</button></div>`;
            }).join('');

        const pct = Math.round((s.laptopVolume || 0) * 100);
        document.getElementById('volSlider').value = pct;
        document.getElementById('volPct').textContent = s.laptopMuted ? 'MUTED' : pct + '%';
        document.getElementById('muteBtn').textContent = s.laptopMuted ? 'Unmute Windows Speakers' : 'Mute Windows Speakers';
        document.getElementById('sysToggle').checked = !!s.systemAudioEnabled;
        document.getElementById('micToggle').checked = !!s.micEnabled;
        const mg = Math.round((s.micGain || 0.75) * 100);
        document.getElementById('micGain').value = mg;
        document.getElementById('micGainLabel').textContent = mg + '%';

        if (s.pairingCode !== lastCode) { lastCode = s.pairingCode; document.getElementById('qrImg').src = '/api/qr.svg?t=' + Date.now(); }
        const level = s.isConnected && !s.isPaused ? Math.max(0.08, Math.min(1, s.audioLevel * 3.2)) : 0.08;
        const now = Date.now() / 180;
        bars.forEach((b, i) => {
          const factor = s.isConnected && !s.isPaused ? (0.45 + 0.55 * Math.abs(Math.sin(now + i * 0.45))) * level : 0.1 + 0.06 * Math.sin(now * 0.5 + i * 0.4);
          b.style.height = Math.round(Math.max(0.08, Math.min(1, factor)) * 100) + '%';
        });
      } catch (e) {}
    }

    async function toggleGroupHost(enabled) {
      await fetch('/api/group-host', { method: 'POST', headers: {'Content-Type':'application/json'}, body: JSON.stringify({ enabled: enabled }) });
      refresh();
    }
    async function toggleOneClickPair(enabled) {
      await fetch('/api/one-click-pair', { method: 'POST', headers: {'Content-Type':'application/json'}, body: JSON.stringify({ enabled: enabled }) });
      refresh();
    }
    async function fastPairAll() {
      await fetch('/api/fast-pair-all', { method: 'POST' });
      refresh();
    }
    async function syncUsb() {
      await fetch('/api/usb-sync', { method: 'POST' });
      refresh();
    }
    async function sendFastPair(ip, port) {
      sentInvites[ip] = Date.now();
      await fetch('/api/fast-pair', { method: 'POST', headers: {'Content-Type':'application/json'}, body: JSON.stringify({ phoneIp: ip, invitePort: port }) });
      refresh();
    }
    async function setVolume(vol, muted) { await fetch('/api/volume', { method: 'POST', headers: {'Content-Type':'application/json'}, body: JSON.stringify({ volume: vol, muted: muted }) }); refresh(); }
    function toggleMute() { setVolume(null, !currentState.laptopMuted); }
    async function updateSources() {
      await fetch('/api/sources', { method: 'POST', headers: {'Content-Type':'application/json'}, body: JSON.stringify({ systemAudio: document.getElementById('sysToggle').checked, micEnabled: document.getElementById('micToggle').checked, micGain: Number(document.getElementById('micGain').value) / 100 }) });
      refresh();
    }
    async function togglePause() { await fetch('/api/stream', { method: 'POST', headers: {'Content-Type':'application/json'}, body: JSON.stringify({ action: currentState.isPaused ? 'resume' : 'pause' }) }); refresh(); }
    async function disconnectAll() { await fetch('/api/stream', { method: 'POST', headers: {'Content-Type':'application/json'}, body: JSON.stringify({ action: 'disconnect' }) }); refresh(); }
    async function disconnectOne(id) { await fetch('/api/stream', { method: 'POST', headers: {'Content-Type':'application/json'}, body: JSON.stringify({ action: 'disconnect', peerId: id }) }); refresh(); }
    async function rotateCode() { await fetch('/api/rotate-code', { method: 'POST' }); refresh(); }
    setInterval(refresh, 160); refresh();
  </script>
</body>
</html>
""";
}
