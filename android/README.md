# DriveBridge (Native Android — Kotlin & Jetpack Compose)

DriveBridge is a bilingual (**Arabic RTL default + English LTR**) Android application that bridges **Android Auto** from your phone onto aftermarket "phone-link" car head units (such as Carbit-based displays without native Android Auto), while also offering a custom automotive **Dashboard** mode and a local **Car Care** companion.

---

## 1. Architecture Overview

- `dev.drivebridge.app.connection` — `ConnectionStateHolder`, `ConnectionPhase`, `WirelessPhase`, `DisplayMode`.
- `dev.drivebridge.app.settings` — `AppSettings` & `SettingsRepository` (Jetpack DataStore Preferences + Car Profiles).
- `dev.drivebridge.app.diagnostics` — `DiagnosticLogger` (ring buffer + rotating file), `FpsCounter`, `PerfSnapshot`, Crash Marker, `ProtocolSniffer` hex dumper, FileProvider log sharing.
- `dev.drivebridge.app.aa` — Android Auto Head-Unit side: `AaFraming`, `AaProtobuf`, `AaIdentity` (external files only), `AaTlsChannel` (client/server auto-fallback), `AaServiceDiscovery`, `AaVideoDecoder`, `AaAudioPlayer`, `AaMicCapture`, `NightModeCalculator`, `AndroidAutoServer` (watchdog + 120s auto-reconnect + `AaReconnectBus`).
- `dev.drivebridge.app.video` — `CarVideoEncoder` (MediaCodec H.264 Baseline with profile-hint fallback), `CarDisplay` (`VirtualDisplay`), `AaCarPresentation`, `DashboardPresentation` (Canvas speedometer + optional offline tiles from `assets/tiles/{z}/{x}/{y}.png`), `TouchKeyboardView`.
- `dev.drivebridge.app.link` — Transport-agnostic `CarTransport` (`UsbAccessoryTransport` with 30s detach grace period, `SocketTransport`, `AdbStyleTransport`), pluggable `CarProtocol` + `ReferenceCarProtocol`, and `CarSession`.
- `dev.drivebridge.app.wireless` — NSD/mDNS discovery, Wi-Fi/Nearby permission handling, `RememberedCar` DataStore persistence.
- `dev.drivebridge.app.service` — `UsbLinkForegroundService` (`connectedDevice|location|microphone`, wake lock, ongoing notification with **Open Android Auto** & **Disconnect** actions).
- `dev.drivebridge.app.care` — Maintenance log, Fuel log (`km/L`), Expenses, editable Workshops, SOS one-tap calling, oil/milestone countdowns.
- `dev.drivebridge.app.update` — JSON update checker with localized `notes_ar` / `notes_en`.
- `dev.drivebridge.app.ui` — Compose Material 3 screens (`SetupWizardScreen`, `HomeScreen`, `NearbyCarsScreen`, `CarCareScreen`, `SettingsScreen`, `HelpScreen`, `AboutScreen`, `DashboardScreen`), plus `CarPreviewActivity` and `DeveloperToolsActivity`.

---

## 2. Build Steps

### Option A — Android Studio
1. Open the `android/` directory in **Android Studio Ladybug (2024.2+)** with **JDK 17** and **Android SDK 35**.
2. Sync Gradle and run **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
3. Output APK: `android/app/build/outputs/apk/debug/app-debug.apk`.

### Option B — Command Line / GitHub Actions
```bash
cd android
gradle assembleDebug --no-daemon
```
Pushing to GitHub automatically runs `.github/workflows/build-apk.yml` and publishes `DriveBridge-APK` as a downloadable artifact.

---

## 3. Head-Unit Certificate (Automatic)

DriveBridge **does not bundle any private key or certificate inside the APK**.
On the first Android Auto start it downloads the public aasdk test identity from
`https://raw.githubusercontent.com/opencardev/aasdk/newdev/cert/`, checks that the key matches
the certificate, and caches it in the app's private storage. Only that first run needs internet.

Optional override: put your own PEM files here and they win over the downloaded ones:

```text
/sdcard/Android/data/dev.drivebridge.app/files/aa/headunit.crt
/sdcard/Android/data/dev.drivebridge.app/files/aa/headunit.key
```

- `headunit.crt`: X.509 certificate chain in PEM format (`-----BEGIN CERTIFICATE-----`).
- `headunit.key`: Unencrypted private key, PKCS#8 (`-----BEGIN PRIVATE KEY-----`) or
  PKCS#1 RSA (`-----BEGIN RSA PRIVATE KEY-----`).

You can push them via ADB:
```bash
adb shell mkdir -p /sdcard/Android/data/dev.drivebridge.app/files/aa
adb push headunit.crt /sdcard/Android/data/dev.drivebridge.app/files/aa/headunit.crt
adb push headunit.key /sdcard/Android/data/dev.drivebridge.app/files/aa/headunit.key
```

Then enable Android Auto's local server on the phone:
1. Open **Android Auto → Settings**.
2. Scroll to **Version** and tap it **10 times** to enable Developer Settings.
3. Open the top-right menu → **Start head unit server**.
4. Test locally without the car using **Home → Open Car Preview** (`CarPreviewActivity`).

---

## 4. Capturing & Implementing a Vendor Car-Screen Protocol

Aftermarket phone-link head units (such as Carbit / QD / PXC screens) use undocumented binary framing over USB Accessory or TCP. DriveBridge isolates framing behind the `CarProtocol` interface (`link/CarProtocol.kt`) so you can plug in your car's protocol cleanly:

1. Connect the phone to the car screen (USB AOA or Wi-Fi TCP).
2. Open **Developer Tools** (`DeveloperToolsActivity`) and ensure **Sniff** is toggled **ON**.
3. Every raw `RX` and `TX` packet on `CarTransport` is captured with byte length, hex dump, and ASCII preview.
4. Tap **Share Logs** to export the hex capture bundle via Android's share sheet (`FileProvider`).
5. Implement a new class extending `CarProtocol` (matching `encodeVideoFrame`, `encodeHeartbeat`, `encodeAppStatus`, and `decodeIncoming` for touch/telemetry packets) and swap `ReferenceCarProtocol()` in `UsbLinkForegroundService.kt`.
