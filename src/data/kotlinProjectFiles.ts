import androidManifestRaw from '../../android/app/src/main/AndroidManifest.xml?raw';
import mainActivityRaw from '../../android/app/src/main/java/com/protonsaga/headunit/MainActivity.kt?raw';
import obd2MockServiceRaw from '../../android/app/src/main/java/com/protonsaga/headunit/obd/Obd2MockService.kt?raw';
import elm327ClientRaw from '../../android/app/src/main/java/com/protonsaga/headunit/obd/Elm327ObdClient.kt?raw';
import overpassServiceRaw from '../../android/app/src/main/java/com/protonsaga/headunit/location/OverpassSpeedLimitService.kt?raw';
import tripSummaryModalRaw from '../../android/app/src/main/java/com/protonsaga/headunit/ui/TripSummaryModal.kt?raw';
import musicAppControllerRaw from '../../android/app/src/main/java/com/protonsaga/headunit/media/MusicAppController.kt?raw';
import radarAlertEngineRaw from '../../android/app/src/main/java/com/protonsaga/headunit/location/RadarAlertEngine.kt?raw';
import carCallOverlayServiceRaw from '../../android/app/src/main/java/com/protonsaga/headunit/call/CarCallOverlayService.kt?raw';
import accessoryFilterRaw from '../../android/app/src/main/res/xml/accessory_filter.xml?raw';
import carVoiceCommandRaw from '../../android/app/src/main/java/com/protonsaga/headunit/voice/CarVoiceCommandManager.kt?raw';
import carNotificationListenerRaw from '../../android/app/src/main/java/com/protonsaga/headunit/notifications/CarNotificationListenerService.kt?raw';
import carConnectionWatchdogRaw from '../../android/app/src/main/java/com/protonsaga/headunit/diagnostics/CarConnectionWatchdog.kt?raw';
import settingsGradleRaw from '../../android/settings.gradle.kts?raw';
import rootBuildGradleRaw from '../../android/build.gradle.kts?raw';
import gradlePropertiesRaw from '../../android/gradle.properties?raw';
import appBuildGradleRaw from '../../android/app/build.gradle.kts?raw';
import themesXmlRaw from '../../android/app/src/main/res/values/themes.xml?raw';
import icLauncherProtonRaw from '../../android/app/src/main/res/drawable/ic_launcher_proton.xml?raw';
import proguardRulesRaw from '../../android/app/proguard-rules.pro?raw';
import githubApkWorkflowRaw from '../../android/.github/workflows/build-apk.yml?raw';

export interface KotlinSourceFile {
  id: string;
  fileName: string;
  path: string;
  zipPath: string;
  summaryAr: string;
  summaryEn: string;
  content: string;
}

export const KOTLIN_PROJECT_FILES: KotlinSourceFile[] = [
  {
    id: 'notification-listener',
    fileName: 'CarNotificationListenerService.kt',
    path: 'android/app/src/main/java/com/protonsaga/headunit/notifications/CarNotificationListenerService.kt',
    zipPath: 'app/src/main/java/com/protonsaga/headunit/notifications/CarNotificationListenerService.kt',
    summaryAr: 'خدمة قراءة الإشعارات (واتساب/رسائل/تيليجرام) والقراءة الصوتية TTS والرد بالصوت إلى نص أو تسجيل صوتي.',
    summaryEn: 'NotificationListenerService with TTS read-aloud, RemoteInput voice-to-text direct reply, and MediaRecorder voice-note capture.',
    content: carNotificationListenerRaw,
  },
  {
    id: 'connection-watchdog',
    fileName: 'CarConnectionWatchdog.kt',
    path: 'android/app/src/main/java/com/protonsaga/headunit/diagnostics/CarConnectionWatchdog.kt',
    zipPath: 'app/src/main/java/com/protonsaga/headunit/diagnostics/CarConnectionWatchdog.kt',
    summaryAr: 'نظام الكشف التلقائي عن مشاكل الاتصال (كابل USB AOA، البلوتوث، GPS، الإنترنت، وصلاحية الإشعارات).',
    summaryEn: 'Background watchdog auto-detecting USB accessory, Bluetooth OBD2, GPS, Internet, and Notification permission problems.',
    content: carConnectionWatchdogRaw,
  },
  {
    id: 'accessory-filter',
    fileName: 'accessory_filter.xml',
    path: 'android/app/src/main/res/xml/accessory_filter.xml',
    zipPath: 'app/src/main/res/xml/accessory_filter.xml',
    summaryAr: 'ملف فلتر USB (AOA) الذي يُظهر تطبيقنا في قائمة الاختيار بدلاً من CarbitLink EasyConnection عند توصيل الهاتف بالسيارة.',
    summaryEn: 'USB Open Accessory (AOA) filter so Android shows Proton Saga Cockpit in the car-connect chooser instead of CarbitLink EasyConnection.',
    content: accessoryFilterRaw,
  },
  {
    id: 'voice-command-manager',
    fileName: 'CarVoiceCommandManager.kt',
    path: 'android/app/src/main/java/com/protonsaga/headunit/voice/CarVoiceCommandManager.kt',
    zipPath: 'app/src/main/java/com/protonsaga/headunit/voice/CarVoiceCommandManager.kt',
    summaryAr: 'مدير الأوامر الصوتية باللغتين العربية والإنجليزية للتحكم بالخريطة والموسيقى والتكييف والمكالمات بدون لمس.',
    summaryEn: 'Hands-free bilingual Arabic/English SpeechRecognizer voice command manager for navigation, music, climate, and calls.',
    content: carVoiceCommandRaw,
  },
  {
    id: 'call-overlay-service',
    fileName: 'CarCallOverlayService.kt',
    path: 'android/app/src/main/java/com/protonsaga/headunit/call/CarCallOverlayService.kt',
    zipPath: 'app/src/main/java/com/protonsaga/headunit/call/CarCallOverlayService.kt',
    summaryAr: 'خدمة ForegroundService لمنع إغلاق النظام للتطبيق عند المكالمات وتوجيه المكالمة عبر لوحة القيادة أو Android Auto.',
    summaryEn: 'Anti-force-close ForegroundService routing incoming calls through Dashboard Overlay or Android Auto HFP without killing the launcher.',
    content: carCallOverlayServiceRaw,
  },
  {
    id: 'radar-engine',
    fileName: 'RadarAlertEngine.kt',
    path: 'android/app/src/main/java/com/protonsaga/headunit/location/RadarAlertEngine.kt',
    zipPath: 'app/src/main/java/com/protonsaga/headunit/location/RadarAlertEngine.kt',
    summaryAr: 'محرك تنبيهات الرادار على غرار Radarbot (حساب الاتجاه والمسافة التنازلية + كاميرات OSM).',
    summaryEn: 'Radarbot-style proximity and directional speed-camera approach engine with OSM highway=speed_camera lookup.',
    content: radarAlertEngineRaw,
  },
  {
    id: 'trip-summary',
    fileName: 'TripSummaryModal.kt',
    path: 'android/app/src/main/java/com/protonsaga/headunit/ui/TripSummaryModal.kt',
    zipPath: 'app/src/main/java/com/protonsaga/headunit/ui/TripSummaryModal.kt',
    summaryAr: 'متتبع الرحلة ونافذة ملخص الرحلة التي تظهر تلقائياً عند توقف السيارة (0 كم/س) لأكثر من 5 دقائق.',
    summaryEn: 'Session TripSessionTracker and Material 3 TripSummaryModal auto-triggered after 5 minutes stationary at 0 km/h.',
    content: tripSummaryModalRaw,
  },
  {
    id: 'music-controller',
    fileName: 'MusicAppController.kt',
    path: 'android/app/src/main/java/com/protonsaga/headunit/media/MusicAppController.kt',
    zipPath: 'app/src/main/java/com/protonsaga/headunit/media/MusicAppController.kt',
    summaryAr: 'وحدة التحكم بتطبيقات الموسيقى (Spotify و YouTube Music) وإرسال أوامر الصوت عبر AudioManager.',
    summaryEn: 'Music app launcher and AudioManager transport controller supporting Spotify and YouTube Music.',
    content: musicAppControllerRaw,
  },
  {
    id: 'obd2-mock',
    fileName: 'Obd2MockService.kt',
    path: 'android/app/src/main/java/com/protonsaga/headunit/obd/Obd2MockService.kt',
    zipPath: 'app/src/main/java/com/protonsaga/headunit/obd/Obd2MockService.kt',
    summaryAr: 'خدمة محاكاة OBD2 عبر Kotlin Coroutines (السرعة، RPM، الحرارة، البطارية، حدود السرعة) قابلة للتفعيل من Demo Mode.',
    summaryEn: 'Toggleable Kotlin Coroutine OBD2 Mock Service cycling realistic speed, RPM, coolant temp, battery voltage, and speed limits.',
    content: obd2MockServiceRaw,
  },
  {
    id: 'main-activity',
    fileName: 'MainActivity.kt',
    path: 'android/app/src/main/java/com/protonsaga/headunit/MainActivity.kt',
    zipPath: 'app/src/main/java/com/protonsaga/headunit/MainActivity.kt',
    summaryAr: 'الواجهة الرئيسية بـ Jetpack Compose Material 3 مع قفل أفقي، وضع ملء الشاشة، ودعم RTL كامل بـ Arrangement.Start / End.',
    summaryEn: 'Jetpack Compose Material 3 entry activity with sensorLandscape lock, immersive mode, LocalLayoutDirection RTL mirroring, and Arrangement.Start/End.',
    content: mainActivityRaw,
  },
  {
    id: 'elm327-client',
    fileName: 'Elm327ObdClient.kt',
    path: 'android/app/src/main/java/com/protonsaga/headunit/obd/Elm327ObdClient.kt',
    zipPath: 'app/src/main/java/com/protonsaga/headunit/obd/Elm327ObdClient.kt',
    summaryAr: 'عميل Bluetooth Classic SPP لمحولات ELM327 مع تهيئة AT وقراءة PIDs الحية وإعادة الاتصال التلقائي.',
    summaryEn: 'Bluetooth Classic SPP client for ELM327 adapters with AT init sequence, PID polling (010D, 010C, 0105, ATRV), and auto-reconnect.',
    content: elm327ClientRaw,
  },
  {
    id: 'overpass-service',
    fileName: 'OverpassSpeedLimitService.kt',
    path: 'android/app/src/main/java/com/protonsaga/headunit/location/OverpassSpeedLimitService.kt',
    zipPath: 'app/src/main/java/com/protonsaga/headunit/location/OverpassSpeedLimitService.kt',
    summaryAr: 'خدمة كشف السرعة المقررة للطريق مجاناً عبر OpenStreetMap Overpass API مع التخزين المؤقت وتنظيم الطلبات.',
    summaryEn: 'Throttled & cached OpenStreetMap Overpass API road speed limit detector (zero API key required).',
    content: overpassServiceRaw,
  },
  {
    id: 'manifest',
    fileName: 'AndroidManifest.xml',
    path: 'android/app/src/main/AndroidManifest.xml',
    zipPath: 'app/src/main/AndroidManifest.xml',
    summaryAr: 'ملف إعدادات أندرويد: قفل أفقي، دعم RTL، الصلاحيات، خدمة الإشعارات، وفلتر USB AOA.',
    summaryEn: 'Android manifest configuring sensorLandscape lock, RTL support, permissions, NotificationListenerService, and USB AOA filter.',
    content: androidManifestRaw,
  },
  {
    id: 'app-gradle',
    fileName: 'app/build.gradle.kts',
    path: 'android/app/build.gradle.kts',
    zipPath: 'app/build.gradle.kts',
    summaryAr: 'ملف بناء Gradle للتطبيق (Compose Material 3، minSdk 26، targetSdk 35) لتوليد ملف APK.',
    summaryEn: 'Android app Gradle script (Jetpack Compose Material 3, minSdk 26, targetSdk 35) ready for APK compilation.',
    content: appBuildGradleRaw,
  },
  {
    id: 'root-gradle',
    fileName: 'build.gradle.kts',
    path: 'android/build.gradle.kts',
    zipPath: 'build.gradle.kts',
    summaryAr: 'ملف Gradle الرئيسي وإصدارات AGP 8.7 و Kotlin 2.0.',
    summaryEn: 'Root Gradle build configuration pinning AGP 8.7.2 and Kotlin 2.0.21.',
    content: rootBuildGradleRaw,
  },
  {
    id: 'settings-gradle',
    fileName: 'settings.gradle.kts',
    path: 'android/settings.gradle.kts',
    zipPath: 'settings.gradle.kts',
    summaryAr: 'تعريف مستودعات Google/Maven Central واسم مشروع ProtonSaga2025Cockpit.',
    summaryEn: 'Gradle settings declaring Google/Maven repositories and :app module.',
    content: settingsGradleRaw,
  },
  {
    id: 'gradle-props',
    fileName: 'gradle.properties',
    path: 'android/gradle.properties',
    zipPath: 'gradle.properties',
    summaryAr: 'إعدادات ذاكرة JVM و AndroidX لبناء APK بسلاسة.',
    summaryEn: 'Gradle JVM memory and AndroidX build flags.',
    content: gradlePropertiesRaw,
  },
  {
    id: 'themes-xml',
    fileName: 'themes.xml',
    path: 'android/app/src/main/res/values/themes.xml',
    zipPath: 'app/src/main/res/values/themes.xml',
    summaryAr: 'ثيم العرض الداكن الكامل للشاشة بدون أشرطة نظام.',
    summaryEn: 'Fullscreen OLED dark NoActionBar Android theme.',
    content: themesXmlRaw,
  },
  {
    id: 'launcher-icon',
    fileName: 'ic_launcher_proton.xml',
    path: 'android/app/src/main/res/drawable/ic_launcher_proton.xml',
    zipPath: 'app/src/main/res/drawable/ic_launcher_proton.xml',
    summaryAr: 'أيقونة تطبيق Proton Saga 2025 Cockpit لملف APK.',
    summaryEn: 'Vector Android launcher icon for Proton Saga 2025 Cockpit APK.',
    content: icLauncherProtonRaw,
  },
  {
    id: 'proguard-rules',
    fileName: 'proguard-rules.pro',
    path: 'android/app/proguard-rules.pro',
    zipPath: 'app/proguard-rules.pro',
    summaryAr: 'قواعد ProGuard لحماية حزم التطبيق عند البناء.',
    summaryEn: 'ProGuard keep rules for release APK compilation.',
    content: proguardRulesRaw,
  },
  {
    id: 'github-apk-workflow',
    fileName: 'build-apk.yml',
    path: 'android/.github/workflows/build-apk.yml',
    zipPath: '.github/workflows/build-apk.yml',
    summaryAr: 'سير عمل GitHub Actions لبناء وتنزيل ملف APK تلقائياً سحابياً بدون تثبيت Android Studio.',
    summaryEn: 'GitHub Actions cloud workflow that automatically compiles and publishes app-debug.apk without local Android Studio.',
    content: githubApkWorkflowRaw,
  },
];
