# Proton : Direct Drive — context for Claude Code

Read this first. It is the hand-off from the sessions that built v1.1 → v1.15.2.

## The product and the owner
- **Proton : Direct Drive** (`dev.drivebridge.app`), an Android app that puts **Android Auto** and a
  custom **CarPlay-style dashboard** on a **Proton Saga** head unit (`JSBD36-PROT`, Carbit
  "phone-link" screen, 1024×600, no native Android Auto). Competitor/reference: **Saga Link**.
- The owner speaks **Egyptian Arabic**: answer in Egyptian Arabic, plain words, no jargon. **App text is
  Modern Standard Arabic, never colloquial** (phone and car). They
  test on the real car and send logs + screenshots. They expect: a signed APK every round,
  screenshots of car + phone screens, and honest "tested / not tested in the car" notes.
- Design taste the owner asked for: **Apple CarPlay-like**, **liquid glass** over a wallpaper,
  real app icons, Arabic that feels native (not mirrored nonsense), nothing clipped at 1024×592.

## Repo layout
- `android/` — **the app** (Kotlin; phone UI in Compose, car screen in classic Views).
- Repo root (`src/`, `index.html`, `package.json`, …) — the original Google AI Studio web
  prototype. Reference only; not shipped.
- `android/local.properties` is git-ignored: `sdk.dir=...` and optional `ORS_API_KEY=` (free OpenRouteService key, backup routing only; empty = FOSSGIS only).
- Signing key is **not** in git: `signing/proton-release.jks` + `signing/keystore.properties`
  (`storeFile`, `keyAlias`, `storePassword`, `keyPassword`). Never print the passwords. Never commit them.

## Build, test, sign (Windows, Git Bash)
```bash
cd android
./gradlew :app:testReleaseUnitTest          # all unit + screenshot + loopback tests (123)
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
- Bump `versionCode` / `versionName` in `android/app/build.gradle.kts` every release (now 36 / 1.20.0).
- Windows gotchas: keep the clone at a **short path** (e.g. `C:\dev\Sagadrive`) — long paths broke
  git/python before (`git config core.longpaths true` helps). Python needs `< /dev/null` in Git Bash.
- JDK 17–21, Android SDK 35, build-tools 35.0.0. Gradle 8.9 via the wrapper.
- Emulator: build with `-Pemulator` (adds the x86_64 map library, installs as `dev.drivebridge.app.test` beside the owner's app; never uninstall theirs). `ACTION_START_WIRELESS` to a dummy TCP
  server runs the real VirtualDisplay/encoder pipeline without a car; reconnect a few times to catch races.

## Architecture (where things live, `android/app/src/main/java/dev/drivebridge/app/`)
- `link/CarbitLink.kt`, `CarbitWire.kt`, `CarTransport.kt` — car link (USB AOA, Carbit protocol).
- `service/UsbLinkForegroundService.kt` — owns the link, encoder, AA server, display mode, **touch routing** (`routeCarTouch`).
- `aa/AndroidAutoServer.kt` — head-unit emulation of Android Auto at `127.0.0.1:5277` (phone's AA "head unit server").
- `video/CarDisplay.kt` — VirtualDisplay + one `CarPresentation`: AA SurfaceView at the bottom, floating controls, dashboard on top. Switching only toggles visibility; AA keeps video focus and its decoder.
- `video/LibreCockpitMap.kt` — the map: MapLibre + OpenFreeMap vector tiles, no key. Raster OSM (`LiveOsmMapView`) only if the native map cannot run. The stock style draws no motorway bridges: `bridges()` adds them. Arrow and camera glide 1 s to the predicted place; position comes snapped from `RoadSafetyEngine.onRoad` (route while navigating, else the matched road).
- `video/CarAlerts.kt` — over-speed heartbeat frame, message heads-up, call card. `notifications/CallControl.kt` — reads/answers calls.
- `video/CarTouchFilter.kt` — removes digitizer jitter before any touch is routed (30 px for Android Auto, whose screens are lists). `CarTouchOwner`: who gets a touch is decided on DOWN and held to UP (deciding per event ate the first tap after each switch back to Android Auto).
- `telemetry/SpeedEstimator.kt` — speed from the raw GPS chip (`GPS_PROVIDER`); the fused provider's speed is smoothed and lags, never use it for speed.
- `video/InfotainmentDashboardView.kt` — the car dashboard (dock, map, media card, drive card, tabs).
- `video/CarKit.kt` (shared car UI kit), `CarSettingsPanel`, `CarMediaPanel` (radio), `ChromeBrowserPanel`,
  `GlassNotificationsPanel`, `CarOverlays.kt` (radar banner, radio dot, `AaOverlayLayer`),
  `DashboardGlass.kt` (wallpapers + `GlassDrawable` blur), `CockpitWidgets.kt` (POI types), `MapTileCache.kt`.
- `video/CarType.kt` — the car typeface (Readex Pro, assets/fonts, 450/620). Every car TextView/Paint uses it; nothing the driver reads is under 14sp. `video/NowPlayingCard.kt` — compact media card.
- `nav/` — `Navigator` (preview → go → stop, voice, reroute, FOSSGIS OSRM `routing.openstreetmap.de` first (keeps `bearings`), OpenRouteService backup only with `ORS_API_KEY` (`api.heigit.org/openrouteservice/v2/...`; the old `api.openrouteservice.org` answers 410 since 2026-11-24); never the public demo `router.project-osrm.org`), `NavRoute` (steps + `NavTracker`), `Places` (Photon search/nearby, ~1 s; Overpass was the slow part). Home/Work are set on the phone (Dashboard tab, `PlacesCard`: name search, pasted Google Maps link or coordinates via `Places.find`, current location) and show the routes from the dashboard chips (voice starts at once), or with the first GPS fix. `video/NavViews.kt` draws banner, bar, list. Traffic colours on the map: `nav/Traffic.kt` (TomTom raster tiles, the owner's own free key from the phone Dashboard tab; nothing without it). ETA has no traffic.
- `contacts/CarContacts.kt` + `video/PhonePanel.kt` — dashboard phone: contacts read live (never stored or sent), search, dial pad, calls through `TelecomManager.placeCall`. No call log, no in-call keypad. Permissions are optional and separate from setup.
- `safety/RoadLocate.kt` — Valhalla `/locate`, backup for limits when every Overpass server fails. `Overpass.kt` races all servers.
- `ChromeBrowserPanel` full-screen video: `onShowCustomView` + a toolbar button (arms `FULLSCREEN_JS`, then sends one real touch because pages need a user gesture). The driving video lock also ends full screen.
- `video/CarPreviewFrame.kt` — phone previews lay out at the car's 1024×592 and scale.
- `video/keyboard/*` — own Arabic/English pop-up keyboard (car screen cannot use the phone IME).
- `dashboard/DashboardPrefs.kt` — **design tokens** + dashboard prefs shared by car and phone (SharedPreferences + StateFlow).
- `media/MediaLibrary.kt` + `video/PhoneMusicView.kt` — phone music apps in the Media screen: current queue (MediaSession) and playlists (MediaBrowser, only if the app allows it; YouTube Music answers "No root for client", checked on the emulator). `MediaSessionController` remembers the last app/song and wakes it on play. A sideways swipe on the media card switches phone ↔ radio.
- `radio/RadioEngine.kt` — Media3 ExoPlayer radio, Egyptian presets resolved by name via Radio Browser API.
- `safety/RoadSafetyEngine.kt` — roads of a 0.03° cell from Overpass (30-day SQLite cache) followed by `RoadTracker` (running cost per road; changing to a road that does not join the last one near the car is expensive, which is how a bridge and the street under it are told apart). Untagged roads show a class estimate (dashed sign, at most 60 inside cities) and **never alert**; over-speed needs a posted limit, good GPS, 3 s, and no other plausible road that allows the speed. Tap the sign = driver's correction. Cameras ahead (±45° and near the car's line): a small capsule for 5 s + one spoken sentence, then soft `RadarBeeper` beeps only in the last ~8 s (min 150 m). Alerts play as USAGE_MEDIA (AA takes NAVIGATION_GUIDANCE during projection: alerts were silent or stopped music). **No audio focus for alerts** (it made Quran/other apps pause): `AlertDucking` only halves our own radio and Android Auto music while speaking. Egypt's cameras ship in `assets/cameras_eg.csv` (OpenStreetMap, ODbL); Radarbot's terms forbid extracting its database, do not import it. Car Settings → Radar → Try plays a pretend camera.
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
- AA density comes from `DashPrefs.aaDpi` (240 on 720p). The mic channel must answer MEDIA_SETUP_REQUEST, and MEDIA_MIC_RESPONSE needs **both** fields (status 0, session 1), or Gemini gets no microphone. Mic PCM respects the phone's window (`max_unacked` in MEDIA_MIC_REQUEST, `MicWindow`, ACK count field 2), 4096-byte chunks; the log says how many chunks the phone confirmed (0 = phone never ACKs: suspect).
- The decoder has its own drain thread; draining only on input hides the last picture until the next frame.
- AA starts ~2 s after the car's CONFIG_CAPTURE (after the car link is up), stops when the link closes.
- Display starts on DASHBOARD; switches to ANDROID_AUTO only when the AA session is live (no black screen), and never by itself once the driver picked the dashboard (`chosenMode`).
- **Microphone:** a service started in the background (phone locked) gets no microphone/location type and hears silence, in Android Auto and the dashboard. `goForeground` steps down through the types, `micReady` says which, `MainActivity.onResume` asks again (`ACTION_REFRESH_TYPES`), and a USB attach shows the app over the lock screen for a moment. `Microphone` log lines give permission, loudness and recogniser errors (never the words).
- Service: START_NOT_STICKY, null intent = stop; 20 s after the car is gone everything (GPS, mic, wake lock) is released.

## Car UI rules (design decisions the owner approved)
- **Spatial layout follows the driver, not the language**: dock on the driver side (LHD → left), map next to it, widgets on the far side — same in Arabic and English. **Text** follows the language.
- **Never mirrored**: media transport (prev/play/next), progress bars, the keyboard's key layout, URL/omnibox fields, numbers like `1280×720` (wrap in `\u2066…\u2069` inside Arabic text).
- Wallpaper is the dashboard view's own background (full-bleed); cards are inset `bezelInset + 10dp` from the edge.
- Glass = blurred wallpaper slice + tint (alpha from the translucency slider) + top highlight + rim. Over Android Auto there is no wallpaper → dark translucent fallback.
- Semantic colours never change with the accent: danger `#FF453A`, warn `#FF9F0A`, ok `#30D158`. Default accent Electric Cyan `#22D3EE`.
- Dock = clock header (weather, or alert pill with one word + messages pill; tap the clock = Settings) + 5 equal slots: Home, Media, Phone, Auto, More (all apps, Messages, Settings). Must fit 592 px height. Dock labels use DIP text: their width is fixed.
- Drive card is larger than the media card (media wraps its content, drive takes the rest). Media card: one row volume − | prev | play | next | volume + (hold repeats) and two dots. **No Phone/Radio button on it** (owner said so twice): a sideways swipe on the whole card switches; the switch with words is in the Media screen.
- **Calls and messages never cover the map** (owner's decision): `bindAlertCard`/`placeAlertCard` put them exactly over the drive card (speed/weather/battery), which comes back after. Ringing call = until answered or declined; answered = 10 s, then a line in the drive card that reopens it; message = 10 s; dictation and the reply countdown live in the same card. Other screens: same size, same corner. A camera ahead takes the same place for 5 s (`RadarCardView`, glowing border), but never from a call or a reply about to go. **Over AA: two bubbles that open downwards** (`video/CarBubbles.kt`, top right over the media picture): `MediaBubbleView` (radio, or phone music while it plays; tap = buttons, closes after 8 s, drag moves it) and `RadarBubbleView` (bubble → open about 5 s → bubble 2.5 s → gone; tap reopens). No messages, calls or over-speed text over AA. Under the camera bubble (1.16): speed and road-limit circles (move up when there is no camera, hidden while the camera card is open). The camera bubble stays until the camera is passed (`s.radar != null`). Opened cards must end above y=390 (AA media buttons).
- **Equal buttons** (1.15.2): phone buttons side by side go in `ButtonRow` (one height), full-width ones are at least 54dp; car settings rows use `rowButton`. A picked option comes from `indexOr`, never `indexOf().coerceAtLeast(n)` (it hid the first choice). Check the phone in English at 360dp and 1.15 font.
- **Touch sizes** (1.15): home controls are 60–85 px on the short side (95 px is the ideal and does not fit); `homeTargetsAreNamedAndLarge` guards sizes and screen-reader names. White on green uses `#16803C`, not `#30D158`.
- **The speed is shown once**: in the drive card; the map pill appears only in full-screen map or while an alert covers the card. Long-press the speed (either place) = save a camera here, with Undo.
- **Night** (`applyNight`, pref `nightDim`): sunset to sunrise a darker wallpaper and a light shade over the dashboard. Text size goes to 125%; above 105% the weather tile is hidden.
- **Voice** (`nav/VoiceCommands.kt`, tested): home/work, nearest fuel/café/service (starts at once), radio station, call a name (opens the filtered list, the driver presses call), camera here, stop navigation, Android Auto; anything else is a place search.
- **Alert bell** (`safety/AlertBell.kt`, synthesized here, not Apple's sound): messages, cameras, over-speed; no audio focus; switch `alertBell`.
- **Accidents are reversible:** a dictated reply is read back and waits (`confirmReply`, Cancel; never sent from a screen that is not visible), a saved place asks before being replaced, the limit sign changes on long press with Undo. `showBanner` takes one action button. Every control already dips on touch (`dispatchTouchEvent`).
- Design audit (whole plan done in 1.13–1.15): `C:/full project/design-audit-1.12.0/report.html`.
- Overlays over AA (`AaOverlayLayer`): touches that START inside an overlay go to it; all others go to AA. Hit rects are computed from layout + translation (not `getHitRect`, which ignored the drag translation).
- Kotlin gotcha: the dashboard builds its layout from `init{}` — any property used during build must be **declared above `init`** (or be a getter); `by lazy`/later initializers are null there.
- Car Settings changes to dock side / text size / language rebuild the dashboard inside `DashboardPresentation`.

## Phone UI
- 3 tabs (`PhoneTab`): **Connect** (status ring/hero, car-screen preview), **Dashboard** (four sections: Places, Look, Sound, Safety), **Settings** (general, car screen, while driving, messages, audio, more → Car Care, wireless, preview, help, logs, dev tools, about).
- Removed on purpose: custom width/height/DPI, orientation, car profiles, the placeholder update feed, AA host/port/TLS role. Don't bring them back to the main settings.

## Tests (`android/app/src/test/...`)
- `link/CarbitLinkLoopbackTest` — a **simulated Proton Saga** drives the real `CarbitLink`: handshake, streams, capture config, video with flow control, NO_FRAME, touches, PXC heartbeat, line noise, unplug. Plus touch mapping into AA video.
- `snap/ScreensSnapshotTest` — Paparazzi renders of the car dashboard at 1024×592 (AR/EN, settings, media, notifications, radar, AA overlay) and phone tabs; `carTouchesReachDashboardControls` sends taps through the exact car→service→dashboard path; `aaOverlay` checks overlay hit areas.
- Paparazzi can't render WebView (browser is built lazily) or run animations (keyboard sheet).

## Status (2026-12-02)
- **v1.20.0** (PC tests only, **not in the car**): recorded Arabic voice pack (`safety/VoicePack.kt`, `assets/voice/` 79 clips, ElevenLabs voice Hanafi, MSA with full tashkeel, made with `tools/voicepack/` via Creative Claw). Nav, distance and camera sentences in Arabic play from clips when every piece is recorded (street names are then dropped); anything else falls back to TTS. `VoicePackTest` checks every fixed sentence is covered.
- **v1.19.5** (PC tests only, **not in the car**): message read-aloud cleaned (`notifications/MessageSpeech.kt`): WhatsApp group titles gave "(2 messages)", flags/emoji and the group name twice to the voice (owner recording 2026-12-02); now one name, no counts, no emoji. Sender on screen is cleaned too.
- **v1.19.4** (PC tests only, **not in the car**): limit sign no longer flickers at junctions — `safety/RoadHold.kt` takes a new road only after 3 s while moving or 25 m (stopped: distance only); over-speed still uses every plausible road. Camera beeps only when over the camera's limit +3 (`beepsFor`; unknown limit still beeps); the spoken sentence stays for every camera.
- **v1.19.3** (emulator, **not in the car**): map glass — cards on the map (search pill, map buttons, chips, speed pill, nav banner/bar, route choices, places list) blur the **map** under them, not the wallpaper (`CarKit.mapGlassBg`, `GlassSource.prepareSmall`, `LibreCockpitMap.snapshot` = TextureView 1/8 grab, `mapGlassTick` every 500 ms in the dashboard); nav banner is green glass. Voice: one language per sentence — nav and radar use the app language (`readAloud(text, arabicVoice)`), in English an Arabic-script street name is left out of the spoken sentence; messages read aloud still pick the voice from their letters.
- **v1.19.2** (PC tests only, **not in the car**): owner wants Google-Maps-style confirm: tapping Home/Work chips or a place in the list now shows the routes + Start (`goSaved(drive=false)`, list → `routeTo`); voice commands still start at once (`goSaved(drive = true)`, `driveTo` for "nearest"). Voice: with internet Google's online voice is preferred (1.19.1 log: on-phone `ar-xa-x-arz-local` q400 sounded robotic to the owner); `Voice` log line says "online". Samsung SM-A346E, Android 16. Same log: limit flipped every few seconds between Mostafa El-Nahas (primary, estimate 60) and residential osm 32690591 — matching near a junction, not fixed yet.
- **v1.19.1** (PC tests only, **not in the car or emulator**): car arrow `iconSize` 1.15 (owner: 0.85 too small). Arrow held still while < 6 km/h until it moves 15–40 m (`RoadSafetyEngine.onRoad` → `heldAt`), and the route snap ignores heading when stopped (it flipped route ↔ road ↔ raw GPS). Voice: Google's TTS engine (`com.google.android.tts`) when installed instead of the phone maker's, best installed voice per language (quality, Egyptian, on-phone first), Arabic rate 0.95; `Voice` log line names engine and voice. Manifest queries `TTS_SERVICE`.
- **v1.19.0** (PC tests + emulator, **not in the car**): route choices on the preview (FOSSGIS `alternatives=3`, `NavRoute.parseOsrmAll`, `Navigator.choose`, `RouteChoicesView` buttons with time/km and Fastest/Shortest, other routes grey on the map). Only search results get a preview; Home/Work and nearby places still start at once (no choices there). Safety effectiveness lines in the app log, tag `Safety` (`safety/SafetyLog.kt`): limit per road and its source, each camera alert (how early/close, speed at it, over or under), cameras passed within 35 m with no alert (`MISSED`), over-speed episodes, a summary every 10 min. Traffic still needs the owner's own free TomTom key (my.tomtom.com, no card, 200K traffic tiles/month); there is no keyless live-traffic source.
- **v1.18.1–1.18.2** (emulator, **not in the car**): nav banner/bar padding is relative (Arabic text side gets the wide padding); owner said the nav UI was too big: green banner one line (34dp arrow, 22/16sp, ~half the height), car arrow `iconSize` 1.5 → 0.85, trip bar spans the map card (text no longer cut, both buttons 52dp).
- **v1.18.0** (PC tests + emulator only, **not in the car**; Sprints 2–3 of `MAPS_AUDIT_AND_UX_PLAN.md`): day map (`liberty`) / night map (`fiord`) follow `checkNight` (`CockpitMap.setNight`); map around Home/Work kept offline (`video/MapOffline.kt`, 12 km, zoom 10–14, both styles, once per place); route failures say why (`NavFailure`: no GPS / offline / no route / server) and the start pill becomes "Retry" (`Navigator.retry`); route framing keeps clear of the search pill, trip bar and buttons (`frameInsets` → `setFrameInsets`); a place picked before the first GPS fix starts once the fix arrives (`waitingPlace`); stale search answers are dropped (`searchSeq`); spoken distances use correct Arabic (مترًا/متر, كيلومترين); trip bar keeps short "26 د" so the arrival time fits. Tests read real saved FOSSGIS and Photon answers (`test/resources/nav/`). Ferrostar not adopted (our tested `NavTracker` stays); MapLibre 11.11 upgrade left for a car test.
- **v1.17.0** (PC tests only, **not in the car**; Sprint 1 of `MAPS_AUDIT_AND_UX_PLAN.md`): routing off the OSRM demo (FOSSGIS + optional ORS, `NavRoute.parseOrs` tested); Google Maps SDK removed (`CockpitMap` interface now in `video/CockpitMap.kt`); map shows a note and retries every 15 s when its style cannot load; GPS banners say "permission refused" / "location off" instead of waiting forever; permanently denied location opens the app settings once per run; failed reroute shows "No connection" and retries every 20 s; MapView is destroyed 3 s after detaching (re-attach safe).
- **v1.16.0** (PC tests only, **not in the car**): AA mic flow control; ringing vs answered call (`CallControl.isRinging`); media bubble shows what really plays; message heads-up only when text changes (WhatsApp live location); Arabic read in an Arabic voice; OSRM start uses car heading (`bearings`); route behind the car is trimmed; slimmer nav banner/bar; bigger car arrow. Frozen picture: the car closes the video stream itself — `car closed video stream:` log line added, not fixed. Dashboard voice commands: not diagnosed (need a log).
- Google Maps scrapers/reverse-engineered repos (e.g. google-maps-reverse-engineered-electron-app, SherlockMaps) were checked 2026-12-02: business-listing scrapers, no tiles/routing, against Google's terms; not used.
- **v1.9.x was driven (2026-12-01 log):** link stable; drops to 15 fps near the end (phone heat). Reported problems are fixed in v1.10.0, checked on the PC and emulator, **not yet in the car**.
- **v1.6.1 was driven:** the USB link is stable (133,200 frames, no drops). Problems found there are fixed in v1.7.0, tested on the PC and emulator but **not yet in the car**. To confirm in the car: touch response, instant AA switch, AA size, Gemini microphone, calls, speed vs. the car's dial.
- v1.8.0 (navigation, full-screen map, phone, fast places) and v1.9.0 (full-screen video, radar voice + siren) were tested on the emulator only, not in the car.
- Call-audio options and the two go/no-go tests: `docs/CALL_AUDIO_PLAN_AR.md` (nothing built yet).
- Call audio cannot be sent to the car over A2DP by an app (Android limit); `CallsGuide` explains the Bluetooth setting.
- Data sources are all free/keyless: OpenFreeMap (map), Photon (places), Overpass (limits, cameras), Valhalla (limit backup), FOSSGIS OSRM (route and steps; optional ORS key as backup), Radio Browser, Open-Meteo. CARTO now needs a key: do not go back to it. Google Maps SDK was removed in 1.17.0 (zero-billing rule): do not add it back.
- Phone wallpaper reading is blocked on Android 14+ for most apps → falls back to the gallery picker.
- Ideas not done: a real MediaSessionService for the radio (today the car-link foreground service keeps it alive), live traffic, call log, Car Care screen restyle to the glass components.
