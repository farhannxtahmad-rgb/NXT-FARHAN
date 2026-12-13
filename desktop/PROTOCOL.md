# Fam Sound Tracker Protocol (`FST1`)

## 1. Ports & Discovery
- **mDNS / DNS-SD Service Type**: `_famsound._tcp.local.`
- **Default TCP Control / Handshake / TCP-Audio Port**: `52410`
- **Default UDP Audio & Clock Sync Port**: `52411`
- **TXT Records**: `name=<host>`, `os=windows`, `ver=1`, `udpPort=52411`

## 2. Pairing & Cryptographic Key Exchange
1. Desktop generates a fresh 6-digit pairing code and an ephemeral NIST P-256 (`secp256r1`) ECDH keypair.
2. QR Code URI format:
   `famsound://pair?host=<ip>&port=52410&udp=52411&code=<6digits>&name=<urlEncodedName>`
3. TCP handshake uses 4-byte Big-Endian length-prefixed UTF-8 JSON frames:
   - Client -> Server: `HELLO { deviceName, publicKeyB64 (X.509 SPKI), udpListenPort, useTcpAudio }`
   - Server -> Client: `CHALLENGE { sessionId, serverName, serverOs, publicKeyB64 (X.509 SPKI), saltB64 (16 bytes), udpPort }`
   - Key derivation:
     `ikm = ecdh_shared_secret || utf8(pairing_code)`
     `session_key = HKDF-SHA256(ikm, salt, info="FamSoundTracker-v1-AES256GCM", len=32)`
   - Client -> Server: `AUTH_PROOF { proofB64 = HMAC-SHA256(session_key, "client-auth:" + sessionId) }`
   - Server -> Client: `AUTH_RESULT { ok, serverProofB64 = HMAC-SHA256(session_key, "server-auth:" + sessionId), message }`

## 3. Binary Wire Header (24 Bytes, Big-Endian)
Used identically over UDP datagrams and post-auth TCP frames:
- `0..1`: Magic `0x46 0x53` (`"FS"`)
- `2`: Version `0x01`
- `3`: Packet Type:
  - `0x01` Downlink Audio (48 kHz Stereo 16-bit little-endian PCM, 5 ms = 960 bytes)
  - `0x02` Uplink Audio (Android Mic -> Laptop, 48 kHz Stereo 16-bit PCM)
  - `0x03` Clock Sync Request (8-byte `t1Us`)
  - `0x04` Clock Sync Response (24-byte `t1Us, t2Us, t3Us`)
  - `0x05` Control JSON (`SET_VOLUME`, `SET_SOURCES`, `CALIBRATION_PING`, `STREAM_PAUSE`, `STREAM_RESUME`)
- `4..5`: Flags (`bit 0 = stereo`, `bit 1 = encrypted`)
- `6..13`: `sequence` (`int64`)
- `14..21`: `timestampUs` (`int64`)
- `22..23`: `payloadLength` (`uint16`)

## 4. AES-256-GCM Authenticated Encryption
- **AAD**: Exact 24-byte header (note: for encryption, `payloadLength` in the header equals `plaintext.length + 16`).
- **Nonce (12 bytes)**:
  - `0`: Direction (`0x01` Desktop->Android, `0x02` Android->Desktop)
  - `1`: Packet Type
  - `2..9`: `sequence` (`int64` Big-Endian)
  - `10..11`: `epoch` (`int16` Big-Endian = `1`)
