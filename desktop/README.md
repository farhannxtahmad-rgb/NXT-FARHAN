# Fam Sound Tracker — Windows & Android Ecosystem

Fam Sound Tracker streams 48 kHz Stereo 16-bit PCM laptop system audio (and optional microphone mix) from Windows to your Android phone over Wi-Fi or USB with NTP clock synchronization, adaptive jitter buffering, and independent speaker volume controls.

## Directory Layout
- `app/` — Native Kotlin + Jetpack Compose Android application (`com.aistudio.famsound.kvrpzx`)
- `desktop/PROTOCOL.md` — FST1 binary wire format, P-256 ECDH + AES-256-GCM cryptography, and clock sync specification
- `desktop/windows/` — C# (.NET 8) Windows companion using WASAPI Loopback (`NAudio`), `AudioEndpointVolume`, and built-in browser dashboard

## Setup & Pairing

### Wi-Fi LAN Mode
1. Ensure your Windows laptop and Android phone are on the same Wi-Fi network (allow TCP `52410` and UDP `52411` in Windows Firewall).
2. Run the Windows companion (`desktop/windows/Start-FamSound-Windows.bat`).
3. Open **Fam Sound Tracker** on Android -> **Connect Devices**.
4. Tap **Scan Laptop Pairing QR** or select your discovered Windows laptop for 1-Click Pair (or enter the 6-digit pairing code shown at `http://localhost:52412/`).

### USB Mode (`adb reverse` or USB Tethering)
1. Enable **USB Debugging** on Android and connect via USB cable.
2. Start the Windows companion (it bridges `adb reverse tcp:52410 tcp:52410` automatically, or you can run `adb reverse tcp:52410 tcp:52410` manually).
3. In Android **Connect Devices**, enable **Auto-Connect on USB Debugging** or tap **Connect Laptop via USB Now**.

---

## Running the Windows Companion (`desktop/windows/`)
Requires Windows 10/11 and the [.NET 8 SDK](https://dotnet.microsoft.com/download/dotnet/8.0):

Double-click `Start-FamSound-Windows.bat`, or run in PowerShell:
```powershell
cd desktop/windows
dotnet restore
dotnet run -c Release
```
This launches the WASAPI Loopback audio server and automatically opens the **Fam Sound Tracker Browser App** at `http://localhost:52412/` (displaying the live QR code, 6-digit pairing code, animated waveform monitor, stream controls, capture sources, and Windows speaker volume/mute controls).

---

## Building & Testing

### Android Unit Tests
```bash
./gradlew :app:testDebugUnitTest
```

### Signed Release APK Build
```bash
./gradlew :app:assembleRelease
```
(Or `./gradlew :app:assembleDebug` using `debug.keystore`.)
