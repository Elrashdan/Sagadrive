# Proton : Direct Drive — context for Claude Code

Read this first. It is the hand-off from the sessions that built v1.1 → v1.6.1.

## The product and the owner
- **Proton : Direct Drive** (`dev.drivebridge.app`), an Android app that puts **Android Auto** and a
  custom **CarPlay-style dashboard** on a **Proton Saga** head unit (`JSBD36-PROT`, Carbit
  "phone-link" screen, 1024×600, no native Android Auto). Competitor/reference: **Saga Link**.
- The owner speaks **Egyptian Arabic**: answer in Egyptian Arabic, plain words, no jargon. They
  test on the real car and send logs + screenshots. They expect: a signed APK every round,
  screenshots of car + phone screens, and honest "tested / not tested in the car" notes.
- Design taste the owner asked for: **Apple CarPlay-like**, **liquid glass** over a wallpaper,
  real app icons, Arabic that feels native (not mirrored nonsense), nothing clipped at 1024×592.

## Repo layout
- `android/` — **the app** (Kotlin; phone UI in Compose, car screen in classic Views).
- Repo root (`src/`, `index.html`, `package.json`, …) — the original Google AI Studio web
  prototype. Reference only; not shipped.
- `android/local.properties` is git-ignored: `sdk.dir=...` and optional `MAPS_API_KEY=` (empty = free OSM map).
- Signing key is **not** in git: `signing/proton-release.jks` + `signing/keystore.properties`
  (`storeFile`, `keyAlias`, `storePassword`, `keyPassword`). Never print the passwords. Never commit them.

## Build, test, sign (Windows, Git Bash)
```bash
cd android
./gradlew :app:testReleaseUnitTest          # all unit + screenshot + loopback tests (41)
./gradlew :app:recordPaparazziRelease       # re-render screenshots → app/src/test/snapshots/images/
./gradlew :app:assembleRelease              # → app/build/outputs/apk/release/app-release-unsigned.apk
```
Sign (apksigner.bat breaks on paths with spaces, so call the jar):
```bash
BT="$ANDROID_HOME/build-tools/35.0.0"
"$BT/zipalign" -f -p 4 app/build/outputs/apk/release/app-release-unsigned.apk /tmp/aligned.apk
STOREPW=... KEYPW=... java -jar "$BT/lib/apksigner.jar" sign --ks ../signing/proton-release.jks \
  --ks-key-alias <alias> --ks-pass env:STOREPW --key-pass env:KEYPW --out ProtonDirectDrive-X.Y.Z.apk /tmp/aligned.apk
```
Read the values from `signing/keystore.properties` into env vars; don't echo them.
- Use the **debug** variant only if `ui-tooling` is downloaded; release is what we ship and test.
- Bump `versionCode` / `versionName` in `android/app/build.gradle.kts` every release (now 8 / 1.6.1).
- Windows gotchas: keep the clone at a **short path** (e.g. `C:\dev\Sagadrive`) — long paths broke
  git/python before (`git config core.longpaths true` helps). Python needs `< /dev/null` in Git Bash.
- JDK 17–21, Android SDK 35, build-tools 35.0.0. Gradle 8.9 via the wrapper.

## Architecture (where things live, `android/app/src/main/java/dev/drivebridge/app/`)
- `link/CarbitLink.kt`, `CarbitWire.kt`, `CarTransport.kt` — car link (USB AOA, Carbit protocol).
- `service/UsbLinkForegroundService.kt` — owns the link, encoder, AA server, display mode, **touch routing** (`routeCarTouch`).
- `aa/AndroidAutoServer.kt` — head-unit emulation of Android Auto at `127.0.0.1:5277` (phone's AA "head unit server").
- `video/CarDisplay.kt` — VirtualDisplay + `AaCarPresentation` (AA video + overlays) / `DashboardPresentation`.
- `video/InfotainmentDashboardView.kt` — the car dashboard (dock, map, media card, drive card, tabs).
- `video/CarKit.kt` (shared car UI kit), `CarSettingsPanel`, `CarMediaPanel` (radio), `ChromeBrowserPanel`,
  `GlassNotificationsPanel`, `CarOverlays.kt` (radar banner, radio capsule, `AaOverlayLayer`),
  `DashboardGlass.kt` (wallpapers + `GlassDrawable` blur), `CockpitWidgets.kt`, `MapTileCache.kt` (CARTO dark @2x, no key).
- `video/keyboard/*` — own Arabic/English pop-up keyboard (car screen cannot use the phone IME).
- `dashboard/DashboardPrefs.kt` — **design tokens** + dashboard prefs shared by car and phone (SharedPreferences + StateFlow).
- `radio/RadioEngine.kt` — Media3 ExoPlayer radio, Egyptian presets resolved by name via Radio Browser API.
- `safety/RoadSafetyEngine.kt` — OSM Overpass speed limit (cached per ~200 m cell in SQLite) + speed cameras ahead (±45°), TTS/chime.
- `ui/screens/*` — phone: `PhoneShell.kt` (3-tab bar), `HomeScreen`, `CompanionCards.kt` (glass components, Dashboard tab content), `SettingsScreen`, `SetupWizardScreen`.

## Carbit protocol facts (hard-won; don't regress)
- ADB-style framing over USB AOA: `CNXN/OPEN/OKAY/WRTE/CLSE`. Header and payload are written as
  **two separate USB transfers**. One unacknowledged WRTE per stream: wait for OKAY (flow control).
- CNXN reply like Saga: if the car offers a real maxdata → version `0x01000001` + that maxdata; banner `device::ro.product.name=jadbd` (no NUL).
- Services: `tcp:10920` mirror data, `tcp:10921` mirror control, `tcp:10922` PXC.
- Video is **pull mode**: car sends `REQ_DATA_NEXT (0x72)`; if no frame within 200 ms answer `NO_FRAME` so it keeps pulling. SPS/PPS go before the first keyframe on each data stream.
- PXC phone→car channel `0x20000` needs heartbeats `0x70000000` every second.
- Touch arrives in car pixels (`CaptureConfig.width×height`, e.g. 1024×600) and is scaled to the encoder size (`encodeWidth×encodeHeight`, 1024×592, 16-aligned) = VirtualDisplay size.
- Link threads run at priority −8 (urgent display) like Saga Link. `stats 5s:` log lines show requests/sent/empty/encoded/backlog — use them to diagnose stalls.
- Encoder: I-frame interval 3 s, `KEY_REPEAT_PREVIOUS_FRAME_AFTER` 100 ms, low-latency, no CBR.

## Android Auto facts
- Detect a running AA head-unit server by **binding** a ServerSocket on 5277 (BindException = running); never connect to probe it.
- Never close with SO_LINGER 0 / RST: send `ShutdownRequest (0x0F)` first, or the phone's AA server wedges.
- AA starts ~2 s after the car's CONFIG_CAPTURE (after the car link is up), stops when the link closes.
- Display starts on DASHBOARD; switches to ANDROID_AUTO only when the AA session is live (no black screen).

## Car UI rules (design decisions the owner approved)
- **Spatial layout follows the driver, not the language**: dock on the driver side (LHD → left), map next to it, widgets on the far side — same in Arabic and English. **Text** follows the language.
- **Never mirrored**: media transport (prev/play/next), progress bars, the keyboard's key layout, URL/omnibox fields, numbers like `1280×720` (wrap in `\u2066…\u2069` inside Arabic text).
- Wallpaper is the dashboard view's own background (full-bleed); cards are inset `bezelInset + 10dp` from the edge.
- Glass = blurred wallpaper slice + tint (alpha from the translucency slider) + top highlight + rim. Over Android Auto there is no wallpaper → dark translucent fallback.
- Semantic colours never change with the accent: danger `#FF453A`, warn `#FF9F0A`, ok `#30D158`. Default accent Electric Cyan `#22D3EE`.
- Dock = header + 4 weighted slots (icon + 11sp label) + one row with App drawer + Settings. Must fit 592 px height.
- Drive card is larger than the media card (weights 1.3 : 1). The media card has no visible Phone/Radio switch (it hid the song); switch lives in the Media screen and car Settings.
- Overlays over AA (`AaOverlayLayer`): touches that START inside an overlay go to it; all others go to AA. Hit rects are computed from layout + translation (not `getHitRect`, which ignored the drag translation).
- Kotlin gotcha: the dashboard builds its layout from `init{}` — any property used during build must be **declared above `init`** (or be a getter); `by lazy`/later initializers are null there.
- Car Settings changes to dock side / text size / language rebuild the dashboard inside `DashboardPresentation`.

## Phone UI
- 3 tabs (`PhoneTab`): **Connect** (status ring/hero, car-screen preview), **Dashboard** (wallpaper/theme, radio favourites, radar, YouTube unlock), **Settings** (general, car screen, while driving, messages, audio, more → Car Care, wireless, preview, help, logs, dev tools, about).
- Removed on purpose: custom width/height/DPI, orientation, car profiles, the placeholder update feed, AA host/port/TLS role. Don't bring them back to the main settings.

## Tests (`android/app/src/test/...`)
- `link/CarbitLinkLoopbackTest` — a **simulated Proton Saga** drives the real `CarbitLink`: handshake, streams, capture config, video with flow control, NO_FRAME, touches, PXC heartbeat, line noise, unplug. Plus touch mapping into AA video.
- `snap/ScreensSnapshotTest` — Paparazzi renders of the car dashboard at 1024×592 (AR/EN, settings, media, notifications, radar, AA overlay) and phone tabs; `carTouchesReachDashboardControls` sends taps through the exact car→service→dashboard path; `aaOverlay` checks overlay hit areas.
- Paparazzi can't render WebView (browser is built lazily) or run animations (keyboard sheet).

## Status (end of 2026-11-30)
- v1.6.1 built and signed. **Nothing from v1.2+ has been confirmed in the car yet.** Earlier field logs showed the screen dropping ~35–40 s in with USB EIO; root causes were fixed in code (flow control, CNXN reply, AA shutdown, link priority) but not field-confirmed. Ask for the log after a drive and read the `stats 5s` lines.
- Data sources are all free/keyless: CARTO dark tiles (OSM), Overpass (limits, cameras, POIs), Radio Browser, Open-Meteo. Google Maps SDK path exists but is dormant without `MAPS_API_KEY`.
- Phone wallpaper reading is blocked on Android 14+ for most apps → falls back to the gallery picker.
- Ideas not done: a real MediaSessionService for the radio (today the car-link foreground service keeps it alive), turn-by-turn routing, Car Care screen restyle to the glass components.
