import settingsGradleRaw from '../../android/settings.gradle.kts?raw';
import rootBuildGradleRaw from '../../android/build.gradle.kts?raw';
import gradlePropertiesRaw from '../../android/gradle.properties?raw';
import appBuildGradleRaw from '../../android/app/build.gradle.kts?raw';
import proguardRulesRaw from '../../android/app/proguard-rules.pro?raw';
import androidManifestRaw from '../../android/app/src/main/AndroidManifest.xml?raw';
import accessoryFilterRaw from '../../android/app/src/main/res/xml/accessory_filter.xml?raw';
import filePathsRaw from '../../android/app/src/main/res/xml/file_paths.xml?raw';
import icLauncherRaw from '../../android/app/src/main/res/drawable/ic_launcher_drivebridge.xml?raw';
import themesXmlRaw from '../../android/app/src/main/res/values/themes.xml?raw';
import stringsEnRaw from '../../android/app/src/main/res/values/strings.xml?raw';
import stringsArRaw from '../../android/app/src/main/res/values-ar/strings.xml?raw';
import connectionStateRaw from '../../android/app/src/main/java/dev/drivebridge/app/connection/ConnectionStateHolder.kt?raw';
import appSettingsRaw from '../../android/app/src/main/java/dev/drivebridge/app/settings/AppSettings.kt?raw';
import diagnosticLoggerRaw from '../../android/app/src/main/java/dev/drivebridge/app/diagnostics/DiagnosticLogger.kt?raw';
import updateCheckerRaw from '../../android/app/src/main/java/dev/drivebridge/app/update/UpdateChecker.kt?raw';
import aaFramingRaw from '../../android/app/src/main/java/dev/drivebridge/app/aa/AaFraming.kt?raw';
import aaProtobufRaw from '../../android/app/src/main/java/dev/drivebridge/app/aa/AaProtobuf.kt?raw';
import aaIdentityRaw from '../../android/app/src/main/java/dev/drivebridge/app/aa/AaIdentity.kt?raw';
import aaTlsChannelRaw from '../../android/app/src/main/java/dev/drivebridge/app/aa/AaTlsChannel.kt?raw';
import aaServiceDiscoveryRaw from '../../android/app/src/main/java/dev/drivebridge/app/aa/AaServiceDiscovery.kt?raw';
import aaMediaCodecsRaw from '../../android/app/src/main/java/dev/drivebridge/app/aa/AaMediaCodecs.kt?raw';
import androidAutoServerRaw from '../../android/app/src/main/java/dev/drivebridge/app/aa/AndroidAutoServer.kt?raw';
import carVideoEncoderRaw from '../../android/app/src/main/java/dev/drivebridge/app/video/CarVideoEncoder.kt?raw';
import carDisplayRaw from '../../android/app/src/main/java/dev/drivebridge/app/video/CarDisplay.kt?raw';
import carTransportRaw from '../../android/app/src/main/java/dev/drivebridge/app/link/CarTransport.kt?raw';
import carProtocolRaw from '../../android/app/src/main/java/dev/drivebridge/app/link/CarProtocol.kt?raw';
import wirelessCarManagerRaw from '../../android/app/src/main/java/dev/drivebridge/app/wireless/WirelessCarManager.kt?raw';
import usbLinkServiceRaw from '../../android/app/src/main/java/dev/drivebridge/app/service/UsbLinkForegroundService.kt?raw';
import carCareModelsRaw from '../../android/app/src/main/java/dev/drivebridge/app/care/CarCareModels.kt?raw';
import driveBridgeAppRaw from '../../android/app/src/main/java/dev/drivebridge/app/DriveBridgeApp.kt?raw';
import themeKtRaw from '../../android/app/src/main/java/dev/drivebridge/app/ui/theme/Theme.kt?raw';
import setupWizardRaw from '../../android/app/src/main/java/dev/drivebridge/app/ui/screens/SetupWizardScreen.kt?raw';
import homeScreenRaw from '../../android/app/src/main/java/dev/drivebridge/app/ui/screens/HomeScreen.kt?raw';
import nearbyCarsRaw from '../../android/app/src/main/java/dev/drivebridge/app/ui/screens/NearbyCarsScreen.kt?raw';
import carCareScreenRaw from '../../android/app/src/main/java/dev/drivebridge/app/ui/screens/CarCareScreen.kt?raw';
import settingsScreenRaw from '../../android/app/src/main/java/dev/drivebridge/app/ui/screens/SettingsScreen.kt?raw';
import helpAboutScreensRaw from '../../android/app/src/main/java/dev/drivebridge/app/ui/screens/HelpAndAboutScreens.kt?raw';
import mainActivityRaw from '../../android/app/src/main/java/dev/drivebridge/app/MainActivity.kt?raw';
import carPreviewActivityRaw from '../../android/app/src/main/java/dev/drivebridge/app/CarPreviewActivity.kt?raw';
import developerToolsActivityRaw from '../../android/app/src/main/java/dev/drivebridge/app/DeveloperToolsActivity.kt?raw';
import readmeRaw from '../../android/README.md?raw';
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
    id: 'readme',
    fileName: 'README.md',
    path: 'android/README.md',
    zipPath: 'README.md',
    summaryAr: 'دليل بناء DriveBridge، وتوفير ملفات شهادة headunit.crt/key، واستخدام أداة Protocol Sniffer.',
    summaryEn: 'DriveBridge build guide, external headunit.crt/key setup, and Protocol Sniffer capture instructions.',
    content: readmeRaw,
  },
  {
    id: 'main-activity',
    fileName: 'MainActivity.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/MainActivity.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/MainActivity.kt',
    summaryAr: 'الواجهة الرئيسية بـ Jetpack Compose Material 3 مع دعم RTL/LTR والتنقل بين الشاشات واستقبال USB AOA.',
    summaryEn: 'Single-activity Jetpack Compose Material 3 shell with RTL/LTR support, Screen enum, and USB accessory launch handling.',
    content: mainActivityRaw,
  },
  {
    id: 'drivebridge-app',
    fileName: 'DriveBridgeApp.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/DriveBridgeApp.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/DriveBridgeApp.kt',
    summaryAr: 'فئة Application لتهيئة المستودعات والسجلات وحفظ علامة الأعطال CrashMarker.',
    summaryEn: 'Application class wiring DataStore repositories, DiagnosticLogger, CrashMarker, and managers.',
    content: driveBridgeAppRaw,
  },
  {
    id: 'aa-server',
    fileName: 'AndroidAutoServer.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/aa/AndroidAutoServer.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/aa/AndroidAutoServer.kt',
    summaryAr: 'منسق جلسة Android Auto مع Watchdog وإعادة الاتصال التلقائي حتى 120 ثانية و AaReconnectBus.',
    summaryEn: 'Android Auto session orchestrator with TLS, service discovery, watchdog, 120s auto-reconnect, and AaReconnectBus.',
    content: androidAutoServerRaw,
  },
  {
    id: 'aa-framing',
    fileName: 'AaFraming.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/aa/AaFraming.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/aa/AaFraming.kt',
    summaryAr: 'تأطير حزم Android Auto وإعادة تجميع الأجزاء متعددة الحزم (Fragment Reassembly).',
    summaryEn: 'Android Auto wire framing, channel/flag headers, and multi-fragment message reassembly.',
    content: aaFramingRaw,
  },
  {
    id: 'aa-protobuf',
    fileName: 'AaProtobuf.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/aa/AaProtobuf.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/aa/AaProtobuf.kt',
    summaryAr: 'مُرمز ومُفكك Protobuf يدوي خفيف لجميع رسائل Android Auto (الإصدار، القنوات، اللمس، الحساسات).',
    summaryEn: 'Hand-written Protobuf encoder/decoder for AA version, auth, discovery, media, touch, ping, night mode, and shutdown.',
    content: aaProtobufRaw,
  },
  {
    id: 'aa-tls',
    fileName: 'AaTlsChannel.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/aa/AaTlsChannel.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/aa/AaTlsChannel.kt',
    summaryAr: 'قناة تشفير TLS باستخدام SSLEngine مع التبديل التلقائي بين دور العميل والخادم.',
    summaryEn: 'SSLEngine TLS tunnel over framed AA stream with automatic client/server role fallback.',
    content: aaTlsChannelRaw,
  },
  {
    id: 'aa-identity',
    fileName: 'AaIdentity.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/aa/AaIdentity.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/aa/AaIdentity.kt',
    summaryAr: 'تحميل شهادة headunit.crt ومفتاح PKCS#8 من التخزين الخارجي للمستخدم فقط بدون أي مفاتيح مدمجة.',
    summaryEn: 'Loads user-provided headunit.crt and headunit.key strictly from <externalFilesDir>/aa/ (zero bundled keys).',
    content: aaIdentityRaw,
  },
  {
    id: 'aa-discovery',
    fileName: 'AaServiceDiscovery.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/aa/AaServiceDiscovery.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/aa/AaServiceDiscovery.kt',
    summaryAr: 'الإعلان عن قدرات الفيديو والصوت والميكروفون واللمس والحساسات لخادم Android Auto.',
    summaryEn: 'Service Discovery Response advertising configurable video sink, PCM audio sinks, mic, touch, and sensors.',
    content: aaServiceDiscoveryRaw,
  },
  {
    id: 'aa-codecs',
    fileName: 'AaMediaCodecs.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/aa/AaMediaCodecs.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/aa/AaMediaCodecs.kt',
    summaryAr: 'فك تشفير فيديو H.264، تشغيل صوت AudioTrack بتوجيه بلوتوث/سماعة، التقاط الميكروفون، والوضع الليلي الفلكي.',
    summaryEn: 'AaVideoDecoder (MediaCodec), AaAudioPlayer (BT/speaker routing), AaMicCapture, and solar NightModeCalculator.',
    content: aaMediaCodecsRaw,
  },
  {
    id: 'car-video-encoder',
    fileName: 'CarVideoEncoder.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/video/CarVideoEncoder.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/video/CarVideoEncoder.kt',
    summaryAr: 'مُرمز فيديو H.264 Baseline لشاشة السيارة مع إعادة المحاولة تلقائياً بدون تلميحات إضافية.',
    summaryEn: 'MediaCodec H.264 Baseline encoder with automatic fallback configure without profile hints.',
    content: carVideoEncoderRaw,
  },
  {
    id: 'car-display',
    fileName: 'CarDisplay.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/video/CarDisplay.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/video/CarDisplay.kt',
    summaryAr: 'شاشة افتراضية VirtualDisplay مع AaCarPresentation و DashboardPresentation ولوحة مفاتيح لمس.',
    summaryEn: 'VirtualDisplay manager with AaCarPresentation, Canvas DashboardPresentation, offline tile support, and TouchKeyboardView.',
    content: carDisplayRaw,
  },
  {
    id: 'car-transport',
    fileName: 'CarTransport.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/link/CarTransport.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/link/CarTransport.kt',
    summaryAr: 'طبقة نقل قابلة للتبديل: USB Accessory (مهلة 30 ثانية)، Socket TCP، و AdbStyleTransport.',
    summaryEn: 'Pluggable CarTransport interface with UsbAccessoryTransport (30s detach grace), SocketTransport, and AdbStyleTransport.',
    content: carTransportRaw,
  },
  {
    id: 'car-protocol',
    fileName: 'CarProtocol.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/link/CarProtocol.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/link/CarProtocol.kt',
    summaryAr: 'واجهة CarProtocol القابلة للتبديل والبروتوكول المرجعي وجلسة CarSession لبث الفيديو واللمس والعداد.',
    summaryEn: 'Pluggable CarProtocol, documented ReferenceCarProtocol, and CarSession video/touch/car-info multiplexer.',
    content: carProtocolRaw,
  },
  {
    id: 'usb-link-service',
    fileName: 'UsbLinkForegroundService.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/service/UsbLinkForegroundService.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/service/UsbLinkForegroundService.kt',
    summaryAr: 'خدمة أمامية (connectedDevice|location|microphone) مع قفل التنبيه وإشعار دائم وزر فتح Android Auto.',
    summaryEn: 'Foreground Service coordinating USB/wireless link, MediaCodec pipeline, wake lock, and ongoing notification.',
    content: usbLinkServiceRaw,
  },
  {
    id: 'wireless-manager',
    fileName: 'WirelessCarManager.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/wireless/WirelessCarManager.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/wireless/WirelessCarManager.kt',
    summaryAr: 'اكتشاف شاشات السيارات عبر Wi-Fi/NSD وحفظ السيارات المتصلة في DataStore.',
    summaryEn: 'NSD/mDNS wireless car screen discovery, permission handling, and RememberedCar persistence.',
    content: wirelessCarManagerRaw,
  },
  {
    id: 'car-care-models',
    fileName: 'CarCareModels.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/care/CarCareModels.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/care/CarCareModels.kt',
    summaryAr: 'وحدة العناية بالسيارة: الصيانة والبنزين (كم/لتر) والمصاريف والورش و SOS مخزنة في DataStore.',
    summaryEn: 'DataStore JSON repository for maintenance, fuel (km/L), expenses, workshops, SOS, and oil/milestone reminders.',
    content: carCareModelsRaw,
  },
  {
    id: 'connection-state',
    fileName: 'ConnectionStateHolder.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/connection/ConnectionStateHolder.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/connection/ConnectionStateHolder.kt',
    summaryAr: 'إدارة حالة الاتصال عبر StateFlow و ConnectionPhase و WirelessPhase.',
    summaryEn: 'Reactive StateFlow<ConnectionSnapshot> state holder with ConnectionPhase and WirelessPhase enums.',
    content: connectionStateRaw,
  },
  {
    id: 'app-settings',
    fileName: 'AppSettings.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/settings/AppSettings.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/settings/AppSettings.kt',
    summaryAr: 'إعدادات الدقة ومعدل الإطارات والصوت و TLS وملفات السيارات عبر DataStore.',
    summaryEn: 'DataStore Preferences settings repository covering display presets, audio routing, TLS role, and car profiles.',
    content: appSettingsRaw,
  },
  {
    id: 'diagnostic-logger',
    fileName: 'DiagnosticLogger.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/diagnostics/DiagnosticLogger.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/diagnostics/DiagnosticLogger.kt',
    summaryAr: 'مسجل الأحداث و Protocol Sniffer بالنظام الست عشري وعداد FPS ومشاركة السجلات عبر FileProvider.',
    summaryEn: 'DiagnosticLogger ring buffer + file, Protocol Sniffer hex dump, FPS counter, crash marker, and FileProvider sharing.',
    content: diagnosticLoggerRaw,
  },
  {
    id: 'update-checker',
    fileName: 'UpdateChecker.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/update/UpdateChecker.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/update/UpdateChecker.kt',
    summaryAr: 'فاحص التحديثات من ملف JSON مع ملاحظات الإصدار بالعربية والإنجليزية.',
    summaryEn: 'JSON update checker with semver comparison and Arabic/English release notes.',
    content: updateCheckerRaw,
  },
  {
    id: 'car-preview-activity',
    fileName: 'CarPreviewActivity.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/CarPreviewActivity.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/CarPreviewActivity.kt',
    summaryAr: 'شاشة معاينة حية لتشغيل جلسة Android Auto واختبار اللمس مباشرة على الهاتف بدون سيارة.',
    summaryEn: 'Standalone debug Car Preview Activity running a real AA session with SurfaceView decode and touch forwarding.',
    content: carPreviewActivityRaw,
  },
  {
    id: 'dev-tools-activity',
    fileName: 'DeveloperToolsActivity.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/DeveloperToolsActivity.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/DeveloperToolsActivity.kt',
    summaryAr: 'شاشة أدوات المطور لعرض Protocol Sniffer و FPS وسجل الأحداث ومشاركتها.',
    summaryEn: 'Developer Tools Activity displaying live FPS, Crash Marker, Protocol Sniffer hex stream, and log export.',
    content: developerToolsActivityRaw,
  },
  {
    id: 'ui-home',
    fileName: 'HomeScreen.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/ui/screens/HomeScreen.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/ui/screens/HomeScreen.kt',
    summaryAr: 'الشاشة الرئيسية بحلقة حالة متحركة ودليل الكابل والتبديل بين Android Auto ولوحة العدادات.',
    summaryEn: 'Home screen with animated ConnectionPhase ring, USB cable guide, and AA/Dashboard mode switch.',
    content: homeScreenRaw,
  },
  {
    id: 'ui-setup',
    fileName: 'SetupWizardScreen.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/ui/screens/SetupWizardScreen.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/ui/screens/SetupWizardScreen.kt',
    summaryAr: 'معالج الإعداد من 3 خطوات (الصلاحيات، خادم Android Auto والشهادة، التوصيل بالسيارة).',
    summaryEn: '3-step Setup Wizard covering permissions, Android Auto Head Unit Server + certificate check, and connection.',
    content: setupWizardRaw,
  },
  {
    id: 'ui-nearby',
    fileName: 'NearbyCarsScreen.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/ui/screens/NearbyCarsScreen.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/ui/screens/NearbyCarsScreen.kt',
    summaryAr: 'شاشة السيارات القريبة مع مؤشر المسح وشارة «سيارتك» والاتصال اليدوي عبر TCP.',
    summaryEn: 'Nearby car discovery screen with scanning indicator, Your Car badges, remembered cars, and manual TCP connect.',
    content: nearbyCarsRaw,
  },
  {
    id: 'ui-care',
    fileName: 'CarCareScreen.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/ui/screens/CarCareScreen.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/ui/screens/CarCareScreen.kt',
    summaryAr: 'شاشة العناية بالسيارة: الملخص والصيانة والبنزين والمصاريف والورش والطوارئ SOS.',
    summaryEn: 'Car Care tabbed screen: Summary, Maintenance, Fuel (km/L), Expenses, Workshops, and one-tap SOS.',
    content: carCareScreenRaw,
  },
  {
    id: 'ui-settings',
    fileName: 'SettingsScreen.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/ui/screens/SettingsScreen.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/ui/screens/SettingsScreen.kt',
    summaryAr: 'شاشة الإعدادات الشاملة للفيديو والصوت والملفات والتحديثات وخيارات TLS المتقدمة.',
    summaryEn: 'Full Settings screen for connection, video, audio, car profiles, updates, and advanced AA/TLS configuration.',
    content: settingsScreenRaw,
  },
  {
    id: 'ui-help-about',
    fileName: 'HelpAndAboutScreens.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/ui/screens/HelpAndAboutScreens.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/ui/screens/HelpAndAboutScreens.kt',
    summaryAr: 'شاشات الأسئلة الشائعة وحول التطبيق ومعاينة لوحة العدادات.',
    summaryEn: 'FAQ Help screen, About screen, and Dashboard preview screen.',
    content: helpAboutScreensRaw,
  },
  {
    id: 'ui-theme',
    fileName: 'Theme.kt',
    path: 'android/app/src/main/java/dev/drivebridge/app/ui/theme/Theme.kt',
    zipPath: 'app/src/main/java/dev/drivebridge/app/ui/theme/Theme.kt',
    summaryAr: 'ألوان وثيم Material 3 الداكن الخاص بتطبيق DriveBridge.',
    summaryEn: 'Original dark automotive Material 3 Compose color scheme for DriveBridge.',
    content: themeKtRaw,
  },
  {
    id: 'manifest',
    fileName: 'AndroidManifest.xml',
    path: 'android/app/src/main/AndroidManifest.xml',
    zipPath: 'app/src/main/AndroidManifest.xml',
    summaryAr: 'ملف AndroidManifest بالصلاحيات وفلتر USB AOA و ForegroundService و FileProvider.',
    summaryEn: 'AndroidManifest declaring permissions, USB AOA intent filter, foregroundServiceType, and FileProvider.',
    content: androidManifestRaw,
  },
  {
    id: 'strings-ar',
    fileName: 'values-ar/strings.xml',
    path: 'android/app/src/main/res/values-ar/strings.xml',
    zipPath: 'app/src/main/res/values-ar/strings.xml',
    summaryAr: 'النصوص العربية الكاملة لتطبيق DriveBridge.',
    summaryEn: 'Complete Arabic (RTL) string resources.',
    content: stringsArRaw,
  },
  {
    id: 'strings-en',
    fileName: 'values/strings.xml',
    path: 'android/app/src/main/res/values/strings.xml',
    zipPath: 'app/src/main/res/values/strings.xml',
    summaryAr: 'النصوص الإنجليزية الكاملة لتطبيق DriveBridge.',
    summaryEn: 'Complete English string resources.',
    content: stringsEnRaw,
  },
  {
    id: 'accessory-filter',
    fileName: 'accessory_filter.xml',
    path: 'android/app/src/main/res/xml/accessory_filter.xml',
    zipPath: 'app/src/main/res/xml/accessory_filter.xml',
    summaryAr: 'فلتر USB Open Accessory للتشغيل التلقائي عند توصيل كابل السيارة.',
    summaryEn: 'USB Open Accessory filter for auto-launch on USB_ACCESSORY_ATTACHED.',
    content: accessoryFilterRaw,
  },
  {
    id: 'file-paths',
    fileName: 'file_paths.xml',
    path: 'android/app/src/main/res/xml/file_paths.xml',
    zipPath: 'app/src/main/res/xml/file_paths.xml',
    summaryAr: 'مسارات FileProvider لمشاركة ملفات السجلات و Protocol Sniffer.',
    summaryEn: 'FileProvider paths enabling secure log & sniffer bundle sharing.',
    content: filePathsRaw,
  },
  {
    id: 'launcher-icon',
    fileName: 'ic_launcher_drivebridge.xml',
    path: 'android/app/src/main/res/drawable/ic_launcher_drivebridge.xml',
    zipPath: 'app/src/main/res/drawable/ic_launcher_drivebridge.xml',
    summaryAr: 'أيقونة متجهة أصلية لتطبيق DriveBridge.',
    summaryEn: 'Original vector launcher icon for DriveBridge.',
    content: icLauncherRaw,
  },
  {
    id: 'themes-xml',
    fileName: 'themes.xml',
    path: 'android/app/src/main/res/values/themes.xml',
    zipPath: 'app/src/main/res/values/themes.xml',
    summaryAr: 'ثيم نافذة أندرويد الداكن بدون شريط عنوان.',
    summaryEn: 'Dark Material NoActionBar Android window theme.',
    content: themesXmlRaw,
  },
  {
    id: 'app-gradle',
    fileName: 'app/build.gradle.kts',
    path: 'android/app/build.gradle.kts',
    zipPath: 'app/build.gradle.kts',
    summaryAr: 'إعدادات وحدة app (Compose Material 3، DataStore، Coroutines، minSdk 26، targetSdk 35).',
    summaryEn: 'App Gradle module configuring Compose Material 3, DataStore, Coroutines, minSdk 26, targetSdk 35.',
    content: appBuildGradleRaw,
  },
  {
    id: 'root-gradle',
    fileName: 'build.gradle.kts',
    path: 'android/build.gradle.kts',
    zipPath: 'build.gradle.kts',
    summaryAr: 'ملف Gradle الرئيسي بإصدارات AGP 8.7.2 و Kotlin 2.0.21.',
    summaryEn: 'Root Gradle file pinning AGP 8.7.2 and Kotlin 2.0.21.',
    content: rootBuildGradleRaw,
  },
  {
    id: 'settings-gradle',
    fileName: 'settings.gradle.kts',
    path: 'android/settings.gradle.kts',
    zipPath: 'settings.gradle.kts',
    summaryAr: 'تعريف مستودعات Google/Maven واسم مشروع DriveBridge.',
    summaryEn: 'Gradle settings declaring repositories and DriveBridge :app module.',
    content: settingsGradleRaw,
  },
  {
    id: 'gradle-props',
    fileName: 'gradle.properties',
    path: 'android/gradle.properties',
    zipPath: 'gradle.properties',
    summaryAr: 'إعدادات ذاكرة JVM و AndroidX لبناء APK.',
    summaryEn: 'Gradle JVM memory and AndroidX flags.',
    content: gradlePropertiesRaw,
  },
  {
    id: 'proguard-rules',
    fileName: 'proguard-rules.pro',
    path: 'android/app/proguard-rules.pro',
    zipPath: 'app/proguard-rules.pro',
    summaryAr: 'قواعد ProGuard لحماية حزمة dev.drivebridge.app.',
    summaryEn: 'ProGuard keep rules for dev.drivebridge.app.',
    content: proguardRulesRaw,
  },
  {
    id: 'github-apk-workflow',
    fileName: 'build-apk.yml',
    path: 'android/.github/workflows/build-apk.yml',
    zipPath: '.github/workflows/build-apk.yml',
    summaryAr: 'سير عمل GitHub Actions لبناء APK أصلي لـ DriveBridge سحابياً.',
    summaryEn: 'GitHub Actions workflow compiling the native DriveBridge APK automatically.',
    content: githubApkWorkflowRaw,
  },
];
