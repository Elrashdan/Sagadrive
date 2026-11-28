import { AppLanguage } from '../types/automotive';

export interface Dictionary {
  appName: string;
  carModel: string;
  tabs: {
    cockpit: string;
    youtube: string;
    browser: string;
    apps: string;
    settings: string;
  };
  status: {
    gpsLocked: string;
    gpsSearching: string;
    obdConnected: string;
    obdDemo: string;
    obdConnecting: string;
    obdDisconnected: string;
    dayMode: string;
    nightMode: string;
  };
  cockpit: {
    googleMaps: string;
    homeWork: string;
    home: string;
    work: string;
    recenter: string;
    speedLimit: string;
    overSpeedWarning: string;
    coolantTemp: string;
    coolantHot: string;
    battery: string;
    lowBatteryWarning: string;
    lowBatteryCritical: string;
    lowBatterySub: string;
    currentConsumption: string;
    fuelUnitL100: string;
    fuelUnitLph: string;
    driveMode: string;
    sourceEcu: string;
    sourceGps: string;
    sourceDemo: string;
    kmh: string;
    rpm: string;
    androidAutoBtn: string;
    phoneBtn: string;
    nowPlaying: string;
    volume: string;
    laneAssistActive: string;
    overpassLive: string;
    cachedLimit: string;
  };
  call: {
    incomingCall: string;
    activeCall: string;
    answer: string;
    decline: string;
    endCall: string;
    mute: string;
    unmute: string;
    quickDial: string;
    favorites: string;
    callNow: string;
    simulateCall: string;
  };
  androidAuto: {
    title: string;
    subtitle: string;
    checkingApps: string;
    hurTitle: string;
    hurDesc: string;
    aaTitle: string;
    aaDesc: string;
    guideTitle: string;
    guideSteps: string[];
    launchHur: string;
    openSettings: string;
    close: string;
    launchedToast: string;
  };
  youtube: {
    back: string;
    home: string;
    reload: string;
    fullscreen: string;
    searchPlaceholder: string;
    quickPicks: string;
    openExternal: string;
  };
  browser: {
    back: string;
    forward: string;
    reload: string;
    home: string;
    go: string;
    urlPlaceholder: string;
    shortcuts: string;
    frameNotice: string;
    openNewTab: string;
  };
  apps: {
    installedApps: string;
    quickPhone: string;
    launchSuccess: string;
  };
  settings: {
    title: string;
    demoSection: string;
    demoToggle: string;
    demoDesc: string;
    scenarioLabel: string;
    scenarios: {
      auto_cycle: string;
      city_cruise: string;
      highway_overspeed: string;
      overheat_test: string;
      low_battery_test: string;
      manual: string;
    };
    manualSpeed: string;
    manualLimit: string;
    obdSection: string;
    obdScan: string;
    obdDisconnect: string;
    obdAutoReconnect: string;
    obdPairedDevices: string;
    obdLivePids: string;
    displaySection: string;
    languageLabel: string;
    themeLabel: string;
    uiScaleLabel: string;
    overspeedBeepLabel: string;
    overspeedBeepDesc: string;
    permissionsSection: string;
    granted: string;
    request: string;
    testCallBtn: string;
    testTripSummaryBtn: string;
    kotlinExportTitle: string;
    kotlinExportDesc: string;
    kotlinExportBtn: string;
  };
  tripSummary: {
    title: string;
    subtitleAuto: string;
    subtitleManual: string;
    distanceLabel: string;
    avgSpeedLabel: string;
    fuelConsumptionLabel: string;
    maxRpmLabel: string;
    drivingTime: string;
    topSpeed: string;
    kmUnit: string;
    resetTrip: string;
    continueDriving: string;
    tripResetToast: string;
    downloadCsv: string;
    csvDownloaded: string;
    csvDownloadedToast: string;
  };
}

export const TRANSLATIONS: Record<AppLanguage, Dictionary> = {
  ar: {
    appName: 'بروتون ساجا 2025',
    carModel: 'Proton Saga 2025 · 1.3L AT',
    tabs: {
      cockpit: 'غرفة القيادة',
      youtube: 'يوتيوب',
      browser: 'المتصفح',
      apps: 'التطبيقات',
      settings: 'الإعدادات',
    },
    status: {
      gpsLocked: 'GPS متصل',
      gpsSearching: 'بحث GPS',
      obdConnected: 'OBD2 متصل',
      obdDemo: 'OBD2 محاكاة',
      obdConnecting: 'جاري الربط',
      obdDisconnected: 'OBD2 مفصول',
      dayMode: 'نهاري',
      nightMode: 'ليلي',
    },
    cockpit: {
      googleMaps: 'خرائط جوجل',
      homeWork: 'المنزل / العمل',
      home: 'المنزل',
      work: 'العمل',
      recenter: 'توسيط',
      speedLimit: 'السرعة القصوى',
      overSpeedWarning: 'تجاوز السرعة المقررة',
      coolantTemp: 'حرارة الموتور',
      coolantHot: 'حرارة مرتفعة',
      battery: 'البطارية',
      lowBatteryWarning: 'تحذير: البطارية منخفضة',
      lowBatteryCritical: 'خطر: شحن البطارية ضعيف جداً',
      lowBatterySub: 'افحص البطارية أو الدينامو',
      currentConsumption: 'الاستهلاك الحالي',
      fuelUnitL100: 'ل/100',
      fuelUnitLph: 'ل/س',
      driveMode: 'الاتصال',
      sourceEcu: 'ECU · OBD2',
      sourceGps: 'GPS احتياطي',
      sourceDemo: 'وضع المحاكاة',
      kmh: 'كم/س',
      rpm: 'لفة/د',
      androidAutoBtn: 'الانتقال إلى Android Auto الكامل',
      phoneBtn: 'المكالمات',
      nowPlaying: 'يعمل الآن',
      volume: 'الصوت',
      laneAssistActive: 'مسار القيادة آمن',
      overpassLive: 'Overpass مباشر',
      cachedLimit: 'محفوظ مؤقتاً',
    },
    call: {
      incomingCall: 'مكالمة واردة',
      activeCall: 'مكالمة جارية',
      answer: 'رد',
      decline: 'رفض',
      endCall: 'إنهاء',
      mute: 'كتم',
      unmute: 'إلغاء الكتم',
      quickDial: 'الاتصال السريع',
      favorites: 'جهات الاتصال المفضلة',
      callNow: 'اتصال',
      simulateCall: 'تجربة مكالمة واردة',
    },
    androidAuto: {
      title: 'الانتقال إلى Android Auto الكامل',
      subtitle: 'فحص تطبيقات العرض والاستقبال المثبتة على الشاشة بالأولوية',
      checkingApps: 'الأولوية الذكية لتشغيل Android Auto',
      hurTitle: '1. Head Unit Reloaded (الأولوية الأولى)',
      hurDesc: 'الحزم المدعومة: gb.xxy.hr أو gb.xxy.trial — يدعم العرض الكامل السلكي واللاسلكي.',
      aaTitle: '2. Android Auto الرسمي (الأولوية الثانية)',
      aaDesc: 'الحزمة: com.google.android.projection.gearhead — تشغيل مباشر لواجهة Projection.',
      guideTitle: 'طريقة تفعيل خادم Android Auto (Head Unit Server)',
      guideSteps: [
        'افتح تطبيق Android Auto على هاتفك وانتقل إلى الإعدادات.',
        'اضغط 10 مرات متتالية على رقم الإصدار لتفعيل وضع المطورين.',
        'من القائمة العلوية اختر «بدء خادم وحدة التحكم» (Start Head Unit Server).',
        'وصّل الهاتف بكابل USB أو نفس شبكة Wi-Fi ثم اضغط تشغيل Head Unit Reloaded.',
      ],
      launchHur: 'تشغيل Head Unit Reloaded',
      openSettings: 'فتح إعدادات Android Auto',
      close: 'إغلاق',
      launchedToast: 'تم إرسال أمر تشغيل Android Auto إلى نظام الشاشة',
    },
    youtube: {
      back: 'رجوع',
      home: 'الرئيسية',
      reload: 'تحديث',
      fullscreen: 'ملء الشاشة',
      searchPlaceholder: 'ابحث في يوتيوب أو ألصق رابط فيديو...',
      quickPicks: 'اختيارات سريعة للقيادة',
      openExternal: 'فتح في نافذة خارجية',
    },
    browser: {
      back: 'رجوع',
      forward: 'تقدم',
      reload: 'تحديث',
      home: 'جوجل',
      go: 'انتقال',
      urlPlaceholder: 'أدخل عنوان الموقع أو كلمة البحث...',
      shortcuts: 'اختصارات سريعة',
      frameNotice: 'بعض المواقع تمنع العرض داخل إطار المتصفح المدمج لأسباب أمنية — في تطبيق أندرويد تعمل مباشرة عبر Android WebView الكامل.',
      openNewTab: 'فتح الرابط',
    },
    apps: {
      installedApps: 'التطبيقات المثبتة',
      quickPhone: 'الهاتف والاتصال السريع',
      launchSuccess: 'جاري تشغيل التطبيق...',
    },
    settings: {
      title: 'إعدادات الشاشة والسيارة',
      demoSection: 'وضع المحاكاة والاختبار (OBD2 Mock Service)',
      demoToggle: 'تفعيل وضع المحاكاة (Demo Mode)',
      demoDesc: 'يحاكي السرعة (0–115 كم/س)، دورات المحرك، الحرارة، البطارية، وحدود السرعة عبر Coroutine للاختبار الفوري.',
      scenarioLabel: 'سيناريو القيادة التجريبي',
      scenarios: {
        auto_cycle: 'دورة تلقائية (مدينة + طريق سريع)',
        city_cruise: 'قيادة داخل المدينة (55–75 كم/س)',
        highway_overspeed: 'اختبار تجاوز السرعة (115 كم/س)',
        overheat_test: 'اختبار تحذير حرارة الموتور (105°C)',
        low_battery_test: 'اختبار تحذير انخفاض البطارية (11.6V)',
        manual: 'تحكم يدوي بالسرعة',
      },
      manualSpeed: 'السرعة اليدوية',
      manualLimit: 'السرعة المقررة للطريق',
      obdSection: 'محول OBD2 بلوتوث (ELM327 SPP)',
      obdScan: 'بحث عن محول ELM327',
      obdDisconnect: 'قطع الاتصال',
      obdAutoReconnect: 'إعادة الاتصال التلقائي عند الانقطاع',
      obdPairedDevices: 'الأجهزة المقترنة المتاحة',
      obdLivePids: 'قراءات PID الحية (ATZ · 010D · 010C · 0105 · ATRV)',
      displaySection: 'اللغة والشاشة والتنبيهات',
      languageLabel: 'لغة الواجهة (اتجاه RTL / LTR تلقائي)',
      themeLabel: 'الوضع الليلي OLED / النهاري',
      uiScaleLabel: 'حجم عناصر الواجهة لشاشة 7 بوصة',
      overspeedBeepLabel: 'تنبيه صوتي عند تجاوز السرعة',
      overspeedBeepDesc: 'إصدار نغمة خفيفة عند تخطي السرعة المقررة للطريق',
      permissionsSection: 'صلاحيات نظام أندرويد واختبار المكالمات',
      granted: 'مفعّلة',
      request: 'تفعيل',
      testCallBtn: 'تجربة شريط المكالمة الواردة الآن',
      testTripSummaryBtn: 'عرض ملخص الرحلة الحالية',
      kotlinExportTitle: 'كود Android Kotlin & Jetpack Compose',
      kotlinExportDesc: 'استعراض ونسخ ملفات المشروع الكاملة (MainActivity, Obd2MockService, RTL Compose Screens, Overpass API).',
      kotlinExportBtn: 'عرض ملفات Kotlin',
    },
    tripSummary: {
      title: 'ملخص الرحلة الحالية',
      subtitleAuto: 'توقفت السيارة لأكثر من 5 دقائق — إليك إحصائيات جلستك الحالية',
      subtitleManual: 'إحصائيات الأداء المباشرة للرحلة الجارية (تظهر تلقائياً عند التوقف 5 دقائق)',
      distanceLabel: 'المسافة المقطوعة',
      avgSpeedLabel: 'متوسط السرعة',
      fuelConsumptionLabel: 'استهلاك الوقود',
      maxRpmLabel: 'أقصى دورات محرك',
      drivingTime: 'مدة القيادة',
      topSpeed: 'أقصى سرعة',
      kmUnit: 'كم',
      resetTrip: 'بدء رحلة جديدة',
      continueDriving: 'متابعة القيادة',
      tripResetToast: 'تم تصفير عداد الرحلة لبدء جلسة جديدة',
      downloadCsv: 'تحميل CSV',
      csvDownloaded: 'تم التحميل',
      csvDownloadedToast: 'تم تصدير إحصائيات الرحلة إلى ملف CSV بنجاح',
    },
  },
  en: {
    appName: 'Proton Saga 2025',
    carModel: 'Proton Saga 2025 · 1.3L AT',
    tabs: {
      cockpit: 'Cockpit',
      youtube: 'YouTube',
      browser: 'Browser',
      apps: 'Apps',
      settings: 'Settings',
    },
    status: {
      gpsLocked: 'GPS Lock',
      gpsSearching: 'GPS Search',
      obdConnected: 'OBD2 Ready',
      obdDemo: 'OBD2 Demo',
      obdConnecting: 'Pairing...',
      obdDisconnected: 'OBD2 Off',
      dayMode: 'Day',
      nightMode: 'Night',
    },
    cockpit: {
      googleMaps: 'Google Maps',
      homeWork: 'Home / Work',
      home: 'Home',
      work: 'Work',
      recenter: 'Recenter',
      speedLimit: 'Speed Limit',
      overSpeedWarning: 'OVER SPEED LIMIT',
      coolantTemp: 'Coolant Temp',
      coolantHot: 'HIGH TEMP',
      battery: 'Battery',
      lowBatteryWarning: 'LOW BATTERY WARNING',
      lowBatteryCritical: 'CRITICAL LOW BATTERY',
      lowBatterySub: 'Check battery or alternator',
      currentConsumption: 'Consumption',
      fuelUnitL100: 'L/100',
      fuelUnitLph: 'L/h',
      driveMode: 'Link',
      sourceEcu: 'ECU · OBD2',
      sourceGps: 'GPS Fallback',
      sourceDemo: 'Demo Mode',
      kmh: 'km/h',
      rpm: 'RPM',
      androidAutoBtn: 'Switch to Full Android Auto',
      phoneBtn: 'Phone',
      nowPlaying: 'Now Playing',
      volume: 'Volume',
      laneAssistActive: 'Lane Guide Normal',
      overpassLive: 'Overpass Live',
      cachedLimit: 'Cached Limit',
    },
    call: {
      incomingCall: 'Incoming Call',
      activeCall: 'Active Call',
      answer: 'Answer',
      decline: 'Decline',
      endCall: 'End Call',
      mute: 'Mute',
      unmute: 'Unmute',
      quickDial: 'Quick Dial',
      favorites: 'Favorite Contacts',
      callNow: 'Call',
      simulateCall: 'Simulate Incoming Call',
    },
    androidAuto: {
      title: 'Switch to Full Android Auto',
      subtitle: 'Smart package launcher checking installed projection receivers in priority order',
      checkingApps: 'Priority Receiver Detection',
      hurTitle: '1. Head Unit Reloaded (Priority 1)',
      hurDesc: 'Packages: gb.xxy.hr or gb.xxy.trial — Full USB & Wi-Fi Android Auto projection.',
      aaTitle: '2. Android Auto (Priority 2)',
      aaDesc: 'Package: com.google.android.projection.gearhead — Native projection launcher.',
      guideTitle: 'How to Enable Android Auto Head Unit Server',
      guideSteps: [
        'Open Android Auto settings on your phone.',
        'Tap the Version section 10 times to unlock Developer Settings.',
        'Open the top menu and tap "Start head unit server".',
        'Connect via USB or Wi-Fi and launch Head Unit Reloaded.',
      ],
      launchHur: 'Launch Head Unit Reloaded',
      openSettings: 'Open Android Auto Settings',
      close: 'Close',
      launchedToast: 'Android Auto launch intent dispatched to head unit',
    },
    youtube: {
      back: 'Back',
      home: 'Home',
      reload: 'Reload',
      fullscreen: 'Fullscreen',
      searchPlaceholder: 'Search YouTube or paste video URL...',
      quickPicks: 'Driver Quick Picks',
      openExternal: 'Open Externally',
    },
    browser: {
      back: 'Back',
      forward: 'Forward',
      reload: 'Reload',
      home: 'Google',
      go: 'Go',
      urlPlaceholder: 'Enter website URL or search query...',
      shortcuts: 'Quick Shortcuts',
      frameNotice: 'Some sites restrict browser iframe embedding — in the native Android APK, all sites load directly inside hardware-accelerated Android WebView.',
      openNewTab: 'Open Link',
    },
    apps: {
      installedApps: 'Installed Apps',
      quickPhone: 'Phone & Quick Dial',
      launchSuccess: 'Launching application...',
    },
    settings: {
      title: 'Head Unit & Vehicle Settings',
      demoSection: 'Demo / Simulation Mode (OBD2 Mock Service)',
      demoToggle: 'Enable Demo / Simulation Mode',
      demoDesc: 'Coroutine-driven realistic simulation of speed (0–115 km/h), RPM, coolant, battery, and changing road speed limits.',
      scenarioLabel: 'Driving Simulation Scenario',
      scenarios: {
        auto_cycle: 'Auto Cycle (City + Highway)',
        city_cruise: 'City Cruise (55–75 km/h)',
        highway_overspeed: 'Overspeed Alert Test (115 km/h)',
        overheat_test: 'Coolant High Temp Alert (105°C)',
        low_battery_test: 'Low Battery Warning Test (11.6V)',
        manual: 'Manual Speed Control',
      },
      manualSpeed: 'Manual Speed',
      manualLimit: 'Simulated Road Limit',
      obdSection: 'Bluetooth OBD2 Adapter (ELM327 SPP)',
      obdScan: 'Scan ELM327 Adapter',
      obdDisconnect: 'Disconnect',
      obdAutoReconnect: 'Auto-reconnect on Bluetooth drop',
      obdPairedDevices: 'Paired ELM327 Adapters',
      obdLivePids: 'Live PID Stream (ATZ · 010D · 010C · 0105 · ATRV)',
      displaySection: 'Language, Theme & Alerts',
      languageLabel: 'Interface Language (Automatic RTL / LTR)',
      themeLabel: 'OLED Night / Day Theme',
      uiScaleLabel: '7-Inch Touch UI Scale',
      overspeedBeepLabel: 'Over-Speed Audio Chime',
      overspeedBeepDesc: 'Play a subtle chime when exceeding the road speed limit',
      permissionsSection: 'Android Permissions & Call Banner Test',
      granted: 'Granted',
      request: 'Grant',
      testCallBtn: 'Trigger Floating Incoming Call Banner',
      testTripSummaryBtn: 'Preview Current Trip Summary',
      kotlinExportTitle: 'Android Kotlin & Jetpack Compose Source',
      kotlinExportDesc: 'Inspect and copy the complete Kotlin Material 3 files (MainActivity, Obd2MockService, RTL Layouts, Overpass API).',
      kotlinExportBtn: 'View Kotlin Files',
    },
    tripSummary: {
      title: 'Trip Summary',
      subtitleAuto: 'Vehicle remained stationary for over 5 minutes — current session summary',
      subtitleManual: 'Live current session statistics (auto-displays after 5 minutes at 0 km/h)',
      distanceLabel: 'Distance Covered',
      avgSpeedLabel: 'Average Speed',
      fuelConsumptionLabel: 'Fuel Consumption',
      maxRpmLabel: 'Max RPM Reached',
      drivingTime: 'Driving Time',
      topSpeed: 'Top Speed',
      kmUnit: 'km',
      resetTrip: 'Start New Trip',
      continueDriving: 'Continue Driving',
      tripResetToast: 'Trip counters reset for a new driving session',
      downloadCsv: 'Download CSV',
      csvDownloaded: 'Downloaded',
      csvDownloadedToast: 'Trip statistics exported as CSV',
    },
  },
};
