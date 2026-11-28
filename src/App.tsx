import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  AppLanguage,
  CallRoutingMode,
  CarLinkState,
  CarNotification,
  ConnectionIssue,
  DrivingScenario,
  GpsPosition,
  IncomingCallState,
  MediaTrack,
  MusicSource,
  NavTab,
  NotificationReply,
  Obd2Telemetry,
  ObdConnectionState,
  ObdDevice,
  PermissionItem,
  RoadSpeedLimitState,
  ThemeMode,
  TripHistoryEntry,
  TripStats,
  UiScale,
} from './types/automotive';
import { TRANSLATIONS } from './i18n/translations';
import {
  calculateFuelEfficiency,
  computeSagaDrivetrain,
  formatElm327RawPids,
  PAIRED_ELM327_DEVICES,
  playOverSpeedChime,
  sampleDemoGpsPosition,
  sampleMockObd2Telemetry,
} from './services/obd2Service';
import { fetchRoadSpeedLimit } from './services/overpassSpeedLimit';
import {
  ActiveRadarAlert,
  detectApproachingRadar,
  fetchNearbyOsmRadars,
  KNOWN_RADAR_LOCATIONS,
  playRadarProximityBeep,
  RadarLocation,
} from './services/radarAlertService';
import { evaluateConnectionIssues } from './services/connectionWatchdog';
import { CarPlayDock } from './components/CarPlayDock';
import { CarStatusBar } from './components/CarStatusBar';
import { IncomingCallBanner } from './components/IncomingCallBanner';
import { RadarAlertBanner } from './components/RadarAlertBanner';
import { NotificationBanner } from './components/NotificationBanner';
import { NativeLinkStatus, PhoneCompanionView } from './components/PhoneCompanionView';
import { LiveMapPanel } from './components/cockpit/LiveMapPanel';
import { SpeedometerMediaPanel } from './components/cockpit/SpeedometerMediaPanel';
import { YouTubeScreen } from './components/screens/YouTubeScreen';
import { BrowserScreen } from './components/screens/BrowserScreen';
import { AppsScreen } from './components/screens/AppsScreen';
import { SettingsScreen } from './components/screens/SettingsScreen';
import { AndroidAutoModal } from './components/modals/AndroidAutoModal';
import { KotlinCodeModal } from './components/modals/KotlinCodeModal';
import { TripSummaryModal } from './components/modals/TripSummaryModal';
import { MusicPlayerModal } from './components/modals/MusicPlayerModal';
import { ClimateControlModal, ClimateState } from './components/modals/ClimateControlModal';
import { VoiceCommandModal } from './components/modals/VoiceCommandModal';
import { NotificationsModal } from './components/modals/NotificationsModal';
import { FirstSetupTutorialModal } from './components/modals/FirstSetupTutorialModal';
import { ConnectionDiagnosticsModal } from './components/modals/ConnectionDiagnosticsModal';

interface NativeAndroidBridge {
  isNativeAndroid?: () => boolean;
  isPhoneFormFactor?: () => boolean;
  setScreenMode?: (mode: 'companion' | 'cockpit') => void;
  refreshLinkStatus?: () => void;
  getHardwareStatus?: () => string;
  listPairedBluetoothDevices?: () => string;
  connectObd2?: (mac: string) => void;
  disconnectObd2?: () => void;
  replyToNotification?: (key: string, text: string) => boolean;
  launchAndroidAuto?: () => boolean;
  launchCarbitLink?: () => boolean;
  launchPackage?: (pkg: string) => boolean;
  openNotificationListenerSettings?: () => void;
  openBluetoothSettings?: () => void;
  dispatchMediaKeyCode?: (keyCode: number) => void;
  adjustVolume?: (raise: boolean) => void;
  getDiagnosticLogs?: () => string;
  shareDiagnosticLogs?: (extraText: string) => void;
}

function getNativeBridge(): NativeAndroidBridge | undefined {
  if (typeof window === 'undefined') return undefined;
  return (window as unknown as { ProtonAndroidBridge?: NativeAndroidBridge }).ProtonAndroidBridge;
}

function isRunningNativeAndroid(): boolean {
  try {
    return Boolean(getNativeBridge()?.isNativeAndroid?.());
  } catch {
    return false;
  }
}

function createParkedTelemetry(): Obd2Telemetry {
  return {
    speedKmh: 0,
    rpm: 0,
    coolantTempC: 0,
    batteryVoltage: 0,
    gear: 'P',
    throttlePct: 0,
    fuelConsumptionLPer100Km: null,
    fuelRateLPerHour: 0,
    source: 'gps',
    rawPids: {
      pid010D: '--',
      pid010C: '--',
      pid0105: '--',
      pid0111: '--',
      atrv: '--',
    },
  };
}

const MEDIA_PLAYLISTS: Record<MusicSource, MediaTrack[]> = {
  spotify: [
    {
      id: 'sp1',
      source: 'spotify',
      titleAr: 'قيادة ليلية · Night Rider',
      titleEn: 'Night Rider · Highway Mix',
      artistAr: 'Spotify · قائمة القيادة',
      artistEn: 'Spotify · Driving Playlist',
      durationSec: 224,
      accent: '#1DB954',
    },
    {
      id: 'sp2',
      source: 'spotify',
      titleAr: 'تملي معاك · ريمكس السيارة',
      titleEn: 'Tamally Maak · Drive Mix',
      artistAr: 'عمرو دياب · Spotify',
      artistEn: 'Amr Diab · Spotify',
      durationSec: 268,
      accent: '#1DB954',
    },
  ],
  ytmusic: [
    {
      id: 'ytm1',
      source: 'ytmusic',
      titleAr: 'راديو الطريق السريع · Synthwave',
      titleEn: 'Highway Synthwave Radio',
      artistAr: 'YouTube Music · بث مباشر',
      artistEn: 'YouTube Music · Live Mix',
      durationSec: 245,
      accent: '#FF0033',
    },
    {
      id: 'ytm2',
      source: 'ytmusic',
      titleAr: 'سهر الليالي · قيادة هادئة',
      titleEn: 'Sahar El Layali · Night Drive',
      artistAr: 'فيروز · YouTube Music',
      artistEn: 'Fairuz · YouTube Music',
      durationSec: 234,
      accent: '#FF0033',
    },
  ],
  bt_audio: [
    {
      id: 'bt1',
      source: 'bt_audio',
      titleAr: 'صوت الهاتف عبر بلوتوث',
      titleEn: 'Bluetooth Phone Audio',
      artistAr: 'A2DP · Proton Saga Audio',
      artistEn: 'A2DP · Proton Saga Audio',
      durationSec: 210,
      accent: '#0284C7',
    },
  ],
};

const INITIAL_PERMISSIONS: PermissionItem[] = [
  {
    id: 'loc',
    androidPermission: 'ACCESS_FINE_LOCATION',
    titleAr: 'الموقع الدقيق (GPS)',
    titleEn: 'Precise Location (GPS)',
    reasonAr: 'للخريطة المباشرة، الرادارات، وحد السرعة',
    reasonEn: 'Live map tracking, speed cameras, and Overpass limits',
    granted: true,
  },
  {
    id: 'bt_connect',
    androidPermission: 'BLUETOOTH_CONNECT',
    titleAr: 'الاتصال بالبلوتوث (OBD2)',
    titleEn: 'Bluetooth Connect (OBD2)',
    reasonAr: 'للربط مع محول ELM327 وقراءة بيانات المحرك',
    reasonEn: 'Pair with ELM327 adapter and read live ECU PIDs',
    granted: true,
  },
  {
    id: 'bt_scan',
    androidPermission: 'BLUETOOTH_SCAN',
    titleAr: 'البحث عن أجهزة بلوتوث',
    titleEn: 'Bluetooth Scan',
    reasonAr: 'لاكتشاف محولات ELM327 القريبة تلقائياً',
    reasonEn: 'Discover nearby ELM327 OBD2 Bluetooth adapters',
    granted: true,
  },
  {
    id: 'phone',
    androidPermission: 'READ_PHONE_STATE',
    titleAr: 'حالة المكالمات الواردة',
    titleEn: 'Phone State (Call Banner)',
    reasonAr: 'لعرض شريط المكالمة العلوي دون إغلاق لوحة القيادة',
    reasonEn: 'Display non-disruptive floating incoming call banner',
    granted: true,
  },
  {
    id: 'notif',
    androidPermission: 'BIND_NOTIFICATION_LISTENER_SERVICE',
    titleAr: 'الوصول للإشعارات والرد الصوتي',
    titleEn: 'Notification Access (Voice Reply)',
    reasonAr: 'لقراءة رسائل واتساب والرد عليها بالتسجيل الصوتي أو الصوت إلى نص',
    reasonEn: 'Read WhatsApp/SMS messages aloud and reply via voice recording or dictation',
    granted: true,
  },
];

const INITIAL_NOTIFICATIONS: CarNotification[] = [
  {
    id: 'notif-1',
    app: 'whatsapp',
    senderAr: 'أحمد طارق',
    senderEn: 'Ahmed Tarek',
    messageAr: 'وصلت عند بوابة التجمع الخامس، هل أنت قريب؟',
    messageEn: 'Just arrived at the 5th Settlement gate, are you close?',
    receivedAt: Date.now() - 1000 * 60 * 4,
    unread: true,
    replies: [],
  },
  {
    id: 'notif-2',
    app: 'messages',
    senderAr: 'مركز خدمة بروتون مصر',
    senderEn: 'Proton Egypt Service',
    messageAr: 'تذكير: موعد الصيانة الدورية لسيارتك Proton Saga 2025 متاح هذا الأسبوع.',
    messageEn: 'Reminder: Scheduled maintenance for your Proton Saga 2025 is available this week.',
    receivedAt: Date.now() - 1000 * 60 * 28,
    unread: true,
    replies: [],
  },
  {
    id: 'notif-3',
    app: 'telegram',
    senderAr: 'سارة محمود',
    senderEn: 'Sara Mahmoud',
    messageAr: 'لا تنسَ إحضار القهوة في طريق العودة!',
    messageEn: 'Don’t forget to grab coffee on your way home!',
    receivedAt: Date.now() - 1000 * 60 * 52,
    unread: false,
    replies: [],
  },
];

const STATIONARY_TRIGGER_MS = 5 * 60 * 1000; // 5 minutes at 0 km/h
const TRIP_HISTORY_STORAGE_KEY = 'proton_saga_trip_history_v1';
const SETUP_COMPLETED_STORAGE_KEY = 'proton_saga_setup_completed_v1';

const SEED_TRIP_HISTORY: TripHistoryEntry[] = [
  {
    id: 'trip-seed-1',
    endedAt: Date.now() - 1000 * 60 * 60 * 4.4,
    distanceKm: 28.4,
    movingSeconds: 1940,
    averageSpeedKmh: 52.7,
    maxSpeedKmh: 104,
    maxRpm: 4120,
    avgConsumptionL100: 6.4,
    routeNameAr: 'طريق النصر ← التجمع الخامس',
    routeNameEn: 'El Nasr Rd → New Cairo 5th Settlement',
  },
  {
    id: 'trip-seed-2',
    endedAt: Date.now() - 1000 * 60 * 60 * 25.2,
    distanceKm: 41.2,
    movingSeconds: 2680,
    averageSpeedKmh: 55.3,
    maxSpeedKmh: 112,
    maxRpm: 4480,
    avgConsumptionL100: 6.1,
    routeNameAr: 'الطريق الدائري ← محور 26 يوليو',
    routeNameEn: 'Ring Road → 26th of July Corridor',
  },
  {
    id: 'trip-seed-3',
    endedAt: Date.now() - 1000 * 60 * 60 * 49.5,
    distanceKm: 12.6,
    movingSeconds: 1120,
    averageSpeedKmh: 40.5,
    maxSpeedKmh: 78,
    maxRpm: 3450,
    avgConsumptionL100: 7.2,
    routeNameAr: 'مصر الجديدة ← وسط البلد',
    routeNameEn: 'Heliopolis → Downtown Cairo',
  },
];

function loadInitialTripHistory(): TripHistoryEntry[] {
  try {
    const raw = window.localStorage.getItem(TRIP_HISTORY_STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

function createEmptyTrip(): TripStats {
  return {
    distanceKm: 0,
    movingSeconds: 0,
    averageSpeedKmh: 0,
    avgConsumptionL100: null,
    maxRpm: 0,
    maxSpeedKmh: 0,
    stationarySeconds: 0,
    startedAt: Date.now(),
  };
}

export default function App() {
  const isNativeAndroid = useMemo(() => isRunningNativeAndroid(), []);

  // Phone Companion vs Car Cockpit view mode:
  // 1) Explicit ?mode=companion or ?mode=cockpit query param from Android MainActivity / CarScreenPresentation
  // 2) Native Android phone form factor -> ALWAYS Phone Companion (SAGA DRIVE LINK)
  // 3) Portrait / mobile phone browser viewport -> ALWAYS Phone Companion
  const [viewMode, setViewMode] = useState<'companion' | 'cockpit'>(() => {
    if (typeof window !== 'undefined') {
      const params = new URLSearchParams(window.location.search);
      const forcedMode = params.get('mode');
      if (forcedMode === 'companion' || forcedMode === 'cockpit') {
        return forcedMode;
      }
      const bridge = getNativeBridge();
      if (bridge?.isNativeAndroid?.()) {
        return bridge.isPhoneFormFactor?.() === false ? 'cockpit' : 'companion';
      }
      if (window.innerWidth < 768 || window.innerHeight > window.innerWidth) {
        return 'companion';
      }
    }
    return 'cockpit';
  });

  // Live responsive sync: when switching to Mobile Preview (portrait / narrow viewport) or back to
  // Landscape Car Screen without a page reload, automatically switch to PhoneCompanionView / Cockpit.
  const lastViewportMobileRef = useRef<boolean>(
    typeof window !== 'undefined'
      ? window.innerWidth < 768 || window.innerHeight > window.innerWidth
      : false
  );

  useEffect(() => {
    if (typeof window === 'undefined') return;
    const params = new URLSearchParams(window.location.search);
    const forcedMode = params.get('mode');
    if (forcedMode === 'companion' || forcedMode === 'cockpit') return;

    const handleResize = () => {
      const isMobileNow = window.innerWidth < 768 || window.innerHeight > window.innerWidth;
      if (isMobileNow !== lastViewportMobileRef.current) {
        lastViewportMobileRef.current = isMobileNow;
        setViewMode(isMobileNow ? 'companion' : 'cockpit');
      }
    };

    window.addEventListener('resize', handleResize);
    return () => window.removeEventListener('resize', handleResize);
  }, []);

  // Real Android Bridge Link Status (SERVER · CABLE · CAR)
  const [linkStatus, setLinkStatus] = useState<NativeLinkStatus>(() => {
    const bridge = getNativeBridge();
    if (bridge?.getHardwareStatus) {
      try {
        const hw = JSON.parse(bridge.getHardwareStatus());
        return {
          serverRunning: Boolean(hw.serverRunning),
          cableConnected: Boolean(hw.cableConnected || hw.usbAccessoryConnected),
          carConnected: Boolean(hw.carConnected),
          accessoryManufacturer: hw.accessoryManufacturer || '',
          accessoryModel: hw.accessoryModel || '',
          accessoryDescription: hw.accessoryDescription || '',
          bluetoothEnabled: Boolean(hw.bluetoothEnabled),
          gpsEnabled: Boolean(hw.gpsEnabled),
          notificationAccessGranted: Boolean(hw.notificationAccessGranted),
          isPhoneFormFactor: Boolean(hw.isPhoneFormFactor),
        };
      } catch {
        // fallback below
      }
    }
    return {
      serverRunning: false,
      cableConnected: false,
      carConnected: false,
      accessoryManufacturer: '',
      accessoryModel: '',
      accessoryDescription: '',
      bluetoothEnabled: false,
      gpsEnabled: false,
      notificationAccessGranted: false,
      isPhoneFormFactor: false,
    };
  });

  // Core Head Unit State (Defaults: Arabic RTL, OLED Dark, REAL LIVE MODE — Demo Mode OFF!)
  const [activeTab, setActiveTab] = useState<NavTab>('cockpit');
  const [lang, setLang] = useState<AppLanguage>('ar');
  const [theme, setTheme] = useState<ThemeMode>('dark');
  const [uiScale, setUiScale] = useState<UiScale>(1);

  // OBD2 & Demo Mode State — Demo Mode OFF by default so real car data is never faked!
  const [demoMode, setDemoMode] = useState<boolean>(false);
  const [scenario, setScenario] = useState<DrivingScenario>('auto_cycle');
  const [manualSpeedKmh, setManualSpeedKmh] = useState<number>(85);
  const [manualLimitKmh, setManualLimitKmh] = useState<number>(80);
  const [overspeedBeep, setOverspeedBeep] = useState<boolean>(true);
  const [radarAlertsEnabled, setRadarAlertsEnabled] = useState<boolean>(true);
  const [obdState, setObdState] = useState<ObdConnectionState>('disconnected');
  const [selectedObdDeviceId, setSelectedObdDeviceId] = useState<string | null>(null);
  const [pairedObdDevices, setPairedObdDevices] = useState<ObdDevice[]>(() => {
    const bridge = getNativeBridge();
    if (bridge?.listPairedBluetoothDevices) {
      try {
        const parsed = JSON.parse(bridge.listPairedBluetoothDevices());
        return Array.isArray(parsed) ? parsed : [];
      } catch {
        return [];
      }
    }
    return [];
  });
  const [autoReconnect, setAutoReconnect] = useState<boolean>(true);

  const [telemetry, setTelemetry] = useState<Obd2Telemetry>(() => createParkedTelemetry());

  // GPS, Road Speed Limit & Radarbot Speed Camera State — real waiting state until GPS locks
  const [gpsStatus, setGpsStatus] = useState<'searching' | 'locked' | 'denied' | 'unavailable'>('searching');
  const [gmpQuotaExceeded, setGmpQuotaExceeded] = useState<boolean>(false);

  const [gps, setGps] = useState<GpsPosition>(() => ({
    lat: 30.0444,
    lng: 31.2357,
    heading: 0,
    gpsSpeedKmh: 0,
    accuracyMeters: 0,
    locked: false,
    roadNameAr: 'في انتظار إشارة GPS...',
    roadNameEn: 'Waiting for GPS signal...',
  }));

  const [speedLimit, setSpeedLimit] = useState<RoadSpeedLimitState>({
    limitKmh: null,
    source: 'unknown',
    lastUpdated: Date.now(),
  });

  const [radars, setRadars] = useState<RadarLocation[]>([]);
  const [dismissedRadarIds, setDismissedRadarIds] = useState<Record<string, number>>({});

  // Trip Session Summary & Persistent History State (auto-opens after 5 mins continuous 0 km/h)
  const [tripStats, setTripStats] = useState<TripStats>(() => createEmptyTrip());
  const [tripHistory, setTripHistory] = useState<TripHistoryEntry[]>(() => loadInitialTripHistory());
  const [tripModalOpen, setTripModalOpen] = useState(false);
  const [tripModalInitialTab, setTripModalInitialTab] = useState<'current' | 'history'>('current');
  const [tripModalAutoTriggered, setTripModalAutoTriggered] = useState(false);

  // Cabin Climate Control State
  const [climateOpen, setClimateOpen] = useState(false);
  const [climate, setClimate] = useState<ClimateState>({
    tempC: 21,
    fanSpeed: 2,
    acOn: true,
    autoMode: true,
    recirculate: true,
    frontDefrost: false,
    rearDefrost: false,
    airflow: 'face',
  });

  // Music Apps State (Spotify, YouTube Music, BT Audio)
  const [musicSource, setMusicSource] = useState<MusicSource>('spotify');
  const [trackIndex, setTrackIndex] = useState(0);
  const [isPlaying, setIsPlaying] = useState(false);
  const [trackElapsedSec, setTrackElapsedSec] = useState(0);
  const [volume, setVolume] = useState(70);
  const [musicHubOpen, setMusicHubOpen] = useState(false);

  // Call Routing, Voice, Notifications, Setup Tutorial, Connection Auto-Detection, Modals, Permissions, Browser URL, Toast
  const [callRoute, setCallRoute] = useState<CallRoutingMode>('dashboard');
  const [incomingCall, setIncomingCall] = useState<IncomingCallState | null>(null);
  const [voiceOpen, setVoiceOpen] = useState(false);
  const [mapFullscreen, setMapFullscreen] = useState(false);
  const [androidAutoOpen, setAndroidAutoOpen] = useState(false);
  const [kotlinModalOpen, setKotlinModalOpen] = useState(false);
  const [notifications, setNotifications] = useState<CarNotification[]>([]);
  const [notificationsOpen, setNotificationsOpen] = useState(false);
  const [selectedNotificationId, setSelectedNotificationId] = useState<string | null>(null);
  const [bannerNotification, setBannerNotification] = useState<CarNotification | null>(null);
  const [setupTutorialOpen, setSetupTutorialOpen] = useState(false);
  const [diagnosticsOpen, setDiagnosticsOpen] = useState(false);
  const [carLinkState, setCarLinkState] = useState<CarLinkState>(() =>
    linkStatus.cableConnected ? 'connected_usb' : 'disconnected'
  );
  const [isOnline, setIsOnline] = useState<boolean>(
    typeof navigator !== 'undefined' ? navigator.onLine : true
  );
  const [browserStartUrl, setBrowserStartUrl] = useState<string | undefined>(undefined);
  const [permissions, setPermissions] = useState<PermissionItem[]>(INITIAL_PERMISSIONS);
  const [toastMessage, setToastMessage] = useState<string | null>(null);

  const t = TRANSLATIONS[lang];
  const elapsedRef = useRef<number>(6);
  const routeProgressRef = useRef<number>(0);
  const lastChimeRef = useRef<number>(0);
  const lastRadarBeepRef = useRef<number>(0);
  const toastTimerRef = useRef<number | null>(null);
  const notifBannerTimerRef = useRef<number | null>(null);

  // Refs for accurate Trip Summary integration, average fuel tracking & 5-minute stationary timer
  const lastTripTickRef = useRef<number>(Date.now());
  const stationarySinceRef = useRef<number | null>(null);
  const autoTriggeredForStopRef = useRef<boolean>(false);
  const fuelSumRef = useRef<{ totalL100: number; samples: number }>({ totalL100: 0, samples: 0 });

  const showToast = useCallback((msg: string) => {
    setToastMessage(msg);
    if (toastTimerRef.current) {
      window.clearTimeout(toastTimerRef.current);
    }
    toastTimerRef.current = window.setTimeout(() => {
      setToastMessage(null);
    }, 3200);
  }, []);

  // Sync HTML dir (RTL/LTR) and dark class cleanly
  useEffect(() => {
    const html = document.documentElement;
    html.dir = lang === 'ar' ? 'rtl' : 'ltr';
    html.lang = lang;
  }, [lang]);

  useEffect(() => {
    const html = document.documentElement;
    if (theme === 'dark') {
      html.classList.add('dark');
    } else {
      html.classList.remove('dark');
    }
  }, [theme]);

  // Persist Trip History in localStorage
  useEffect(() => {
    try {
      window.localStorage.setItem(TRIP_HISTORY_STORAGE_KEY, JSON.stringify(tripHistory));
    } catch {
      // Ignore storage quota issues in restricted iframes
    }
  }, [tripHistory]);

  // Listen for Google Maps Platform quota exhaustion events (Case A Demo Key Defense)
  useEffect(() => {
    const onQuotaExceeded = () => setGmpQuotaExceeded(true);
    window.addEventListener('gmp-quota-exceeded', onQuotaExceeded);
    return () => window.removeEventListener('gmp-quota-exceeded', onQuotaExceeded);
  }, []);

  // Monitor Real Network Online / Offline Status for Connection Auto-Detection
  useEffect(() => {
    const onOnline = () => setIsOnline(true);
    const onOffline = () => setIsOnline(false);
    window.addEventListener('online', onOnline);
    window.addEventListener('offline', onOffline);
    return () => {
      window.removeEventListener('online', onOnline);
      window.removeEventListener('offline', onOffline);
    };
  }, []);

  // Live Auto-Detected Connection Problems across USB/CarbitLink, OBD2, GPS, Internet & Permissions
  const connectionIssues: ConnectionIssue[] = useMemo(
    () =>
      evaluateConnectionIssues({
        carLinkState,
        obdState,
        demoMode,
        gps,
        online: isOnline,
        permissions,
      }),
    [carLinkState, obdState, demoMode, gps, isOnline, permissions]
  );

  const unreadNotificationsCount = useMemo(
    () => notifications.filter((n) => n.unread).length,
    [notifications]
  );

  // Demo Mode / OBD2 Mock Service Loop (200ms smooth gauge updates, mirroring Kotlin Coroutine)
  useEffect(() => {
    if (!demoMode) return;
    setObdState('demo');

    const tickMs = 200;
    const interval = window.setInterval(() => {
      elapsedRef.current += tickMs / 1000;
      const sample = sampleMockObd2Telemetry(elapsedRef.current, scenario, manualSpeedKmh);
      setTelemetry(sample);

      // Advance vehicle along simulated Cairo route proportional to speed
      const step = (sample.speedKmh / 3600) * 0.28;
      routeProgressRef.current += sample.speedKmh > 0 ? Math.max(0.0008, step) : 0;
      const pos = sampleDemoGpsPosition(routeProgressRef.current);

      setGps({
        lat: pos.lat,
        lng: pos.lng,
        heading: pos.heading,
        gpsSpeedKmh: sample.speedKmh,
        accuracyMeters: 4,
        locked: true,
        roadNameAr: pos.roadNameAr,
        roadNameEn: pos.roadNameEn,
      });

      const activeLimit =
        scenario === 'manual'
          ? manualLimitKmh
          : scenario === 'highway_overspeed'
          ? 100
          : pos.speedLimit;

      setSpeedLimit({
        limitKmh: activeLimit,
        source: 'demo',
        roadName: lang === 'ar' ? pos.roadNameAr : pos.roadNameEn,
        lastUpdated: Date.now(),
      });
    }, tickMs);

    return () => window.clearInterval(interval);
  }, [demoMode, scenario, manualSpeedKmh, manualLimitKmh, lang]);

  // Real Native Android Bridge Listeners (GPS, ELM327 OBD2, Notifications, USB/AA Server Link Status)
  const refreshPairedObdDevices = useCallback(() => {
    const bridge = getNativeBridge();
    if (bridge?.listPairedBluetoothDevices) {
      try {
        const parsed = JSON.parse(bridge.listPairedBluetoothDevices());
        setPairedObdDevices(Array.isArray(parsed) ? parsed : []);
        return;
      } catch {
        setPairedObdDevices([]);
        return;
      }
    }
    setPairedObdDevices(demoMode ? PAIRED_ELM327_DEVICES : []);
  }, [demoMode]);

  useEffect(() => {
    refreshPairedObdDevices();
  }, [refreshPairedObdDevices]);

  useEffect(() => {
    const w = window as unknown as {
      onNativeGpsUpdate?: (data: {
        lat: number;
        lng: number;
        speedKmh: number;
        heading: number;
        accuracy: number;
      }) => void;
      onNativeObd2Update?: (data: {
        speedKmh: number;
        rpm: number;
        coolantTempC: number;
        batteryVoltage: number;
        throttlePct: number;
        fuelConsumptionLPer100Km: number | null;
        fuelRateLPerHour: number;
        isConnected: boolean;
      }) => void;
      onNativeNotificationsUpdate?: (
        items: Array<{
          id: string;
          app: 'whatsapp' | 'telegram' | 'messages';
          sender: string;
          message: string;
          receivedAt: number;
        }>
      ) => void;
      onNativeLinkStatusUpdate?: (status: NativeLinkStatus) => void;
    };

    w.onNativeGpsUpdate = async (data) => {
      if (demoMode) return;
      const speedKmh = Math.max(0, Math.round(data.speedKmh || 0));
      setGps((prev) => ({
        lat: data.lat,
        lng: data.lng,
        heading: Number.isFinite(data.heading) ? data.heading : prev.heading,
        gpsSpeedKmh: speedKmh,
        accuracyMeters: Math.round(data.accuracy || 10),
        locked: true,
        roadNameAr: prev.roadNameAr === 'في انتظار إشارة GPS...' ? 'موقعك الحالي (GPS)' : prev.roadNameAr,
        roadNameEn: prev.roadNameEn === 'Waiting for GPS signal...' ? 'Current GPS Location' : prev.roadNameEn,
      }));

      if (obdState !== 'connected') {
        setTelemetry((prev) => ({
          ...createParkedTelemetry(),
          speedKmh,
          gear: speedKmh > 0 ? computeSagaDrivetrain(speedKmh, 'city_cruise').gear : 'P',
          source: 'gps',
          rawPids: prev.rawPids,
        }));
      }

      try {
        const [limitRes, osmRadars] = await Promise.all([
          fetchRoadSpeedLimit(data.lat, data.lng),
          fetchNearbyOsmRadars(data.lat, data.lng),
        ]);
        setSpeedLimit(limitRes);
        if (limitRes.roadName) {
          setGps((prev) => ({
            ...prev,
            roadNameAr: limitRes.roadName || prev.roadNameAr,
            roadNameEn: limitRes.roadName || prev.roadNameEn,
          }));
        }
        if (osmRadars.length > 0) {
          setRadars((prev) => {
            const existingIds = new Set(prev.map((r) => r.id));
            const uniqueNew = osmRadars.filter((r) => !existingIds.has(r.id));
            return uniqueNew.length > 0 ? [...prev, ...uniqueNew] : prev;
          });
        }
      } catch {
        // Ignore network lookup failure when offline
      }
    };

    w.onNativeObd2Update = (data) => {
      if (demoMode) return;
      if (!data.isConnected) {
        setObdState('disconnected');
        return;
      }
      setObdState('connected');
      const drivetrain = computeSagaDrivetrain(data.speedKmh, 'city_cruise');
      setTelemetry({
        speedKmh: data.speedKmh,
        rpm: data.rpm,
        coolantTempC: data.coolantTempC,
        batteryVoltage: Number(data.batteryVoltage.toFixed(1)),
        gear: data.speedKmh > 0 ? drivetrain.gear : 'P',
        throttlePct: data.throttlePct,
        fuelConsumptionLPer100Km: data.fuelConsumptionLPer100Km,
        fuelRateLPerHour: data.fuelRateLPerHour,
        source: 'obd2',
        rawPids: formatElm327RawPids(
          data.speedKmh,
          data.rpm,
          data.coolantTempC,
          data.batteryVoltage,
          data.throttlePct
        ),
      });
    };

    w.onNativeNotificationsUpdate = (items) => {
      if (!Array.isArray(items)) return;
      setNotifications((prev) => {
        const existingMap = new Map(prev.map((n) => [n.id, n]));
        return items.map((item) => {
          const prevItem = existingMap.get(item.id);
          return {
            id: item.id,
            app: item.app,
            senderAr: item.sender,
            senderEn: item.sender,
            messageAr: item.message,
            messageEn: item.message,
            receivedAt: item.receivedAt || Date.now(),
            unread: prevItem ? prevItem.unread : true,
            replies: prevItem ? prevItem.replies : [],
          };
        });
      });
    };

    w.onNativeLinkStatusUpdate = (status) => {
      setLinkStatus(status);
      setCarLinkState(status.cableConnected ? 'connected_usb' : 'disconnected');
      setPermissions((prev) =>
        prev.map((p) => {
          if (p.id === 'notif') return { ...p, granted: status.notificationAccessGranted };
          if (p.id === 'loc') return { ...p, granted: status.gpsEnabled || p.granted };
          if (p.id === 'bt_connect') return { ...p, granted: status.bluetoothEnabled || p.granted };
          return p;
        })
      );
    };

    return () => {
      w.onNativeGpsUpdate = undefined;
      w.onNativeObd2Update = undefined;
      w.onNativeNotificationsUpdate = undefined;
      w.onNativeLinkStatusUpdate = undefined;
    };
  }, [demoMode, obdState]);

  // Real Browser Geolocation Fallback when Demo Mode is OFF and NOT on Native Android
  useEffect(() => {
    if (demoMode || isNativeAndroid) return;
    if (!('geolocation' in navigator)) {
      setGpsStatus('unavailable');
      setGps((prev) => ({ ...prev, locked: false }));
      return;
    }

    const watchId = navigator.geolocation.watchPosition(
      async (position) => {
        const lat = position.coords.latitude;
        const lng = position.coords.longitude;
        const heading = position.coords.heading ?? 0;
        const gpsSpeedKmh =
          position.coords.speed !== null && position.coords.speed >= 0
            ? Math.round(position.coords.speed * 3.6)
            : 0;

        setGpsStatus('locked');
        setGps((prev) => ({
          lat,
          lng,
          heading: Number.isNaN(heading) ? prev.heading : heading,
          gpsSpeedKmh,
          accuracyMeters: Math.round(position.coords.accuracy || 10),
          locked: true,
          roadNameAr: prev.roadNameAr === 'في انتظار إشارة GPS...' ? 'موقعك الحالي (GPS)' : prev.roadNameAr,
          roadNameEn: prev.roadNameEn === 'Waiting for GPS signal...' ? 'Current GPS Location' : prev.roadNameEn,
        }));

        // Honest GPS-only telemetry: never fabricate RPM, Coolant Temp, or Battery Voltage!
        if (obdState !== 'connected') {
          setTelemetry({
            ...createParkedTelemetry(),
            speedKmh: gpsSpeedKmh,
            gear: gpsSpeedKmh > 0 ? computeSagaDrivetrain(gpsSpeedKmh, 'city_cruise').gear : 'P',
            source: 'gps',
          });
        }

        try {
          const [limitRes, osmRadars] = await Promise.all([
            fetchRoadSpeedLimit(lat, lng),
            fetchNearbyOsmRadars(lat, lng),
          ]);
          setSpeedLimit(limitRes);
          if (limitRes.roadName) {
            setGps((prev) => ({
              ...prev,
              roadNameAr: limitRes.roadName || prev.roadNameAr,
              roadNameEn: limitRes.roadName || prev.roadNameEn,
            }));
          }
          if (osmRadars.length > 0) {
            setRadars((prev) => {
              const existingIds = new Set(prev.map((r) => r.id));
              const uniqueNew = osmRadars.filter((r) => !existingIds.has(r.id));
              return uniqueNew.length > 0 ? [...prev, ...uniqueNew] : prev;
            });
          }
        } catch {
          // ignore network errors
        }
      },
      (err) => {
        setGpsStatus(err.code === err.PERMISSION_DENIED ? 'denied' : 'unavailable');
        setGps((prev) => ({ ...prev, locked: false }));
      },
      { enableHighAccuracy: true, maximumAge: 3000, timeout: 10000 }
    );

    return () => navigator.geolocation.clearWatch(watchId);
  }, [demoMode, isNativeAndroid, obdState]);

  const handleRequestLiveGps = useCallback(() => {
    if (demoMode) {
      showToast(
        lang === 'ar'
          ? 'وضع المحاكاة مفعل — أوقفه من الإعدادات لعرض موقعك الحقيقي'
          : 'Demo mode is active — turn it off in Settings for live GPS'
      );
      return;
    }

    if (isNativeAndroid) {
      getNativeBridge()?.refreshLinkStatus?.();
      showToast(
        lang === 'ar'
          ? 'جاري تحديث إشارة GPS من الهاتف...'
          : 'Refreshing live phone GPS signal...'
      );
      return;
    }

    if (!('geolocation' in navigator)) {
      setGpsStatus('unavailable');
      showToast(
        lang === 'ar'
          ? 'المتصفح لا يدعم خدمة تحديد الموقع GPS.'
          : 'Browser geolocation is not supported on this device.'
      );
      return;
    }

    setGpsStatus('searching');
    showToast(
      lang === 'ar' ? 'جاري تحديد موقعك الفعلي (GPS)...' : 'Locating your live GPS position...'
    );

    navigator.geolocation.getCurrentPosition(
      (position) => {
        const lat = position.coords.latitude;
        const lng = position.coords.longitude;
        const heading = position.coords.heading ?? 0;
        const gpsSpeedKmh =
          position.coords.speed !== null && position.coords.speed >= 0
            ? Math.round(position.coords.speed * 3.6)
            : 0;
        setGpsStatus('locked');
        setGps((prev) => ({
          ...prev,
          lat,
          lng,
          heading: Number.isNaN(heading) ? prev.heading : heading,
          gpsSpeedKmh,
          accuracyMeters: Math.round(position.coords.accuracy || 10),
          locked: true,
          roadNameAr: 'موقعك الحالي (GPS)',
          roadNameEn: 'Current GPS Location',
        }));
        showToast(
          lang === 'ar'
            ? 'تم تحديد موقعك الحقيقي بنجاح'
            : 'Live GPS location locked'
        );
      },
      (err) => {
        const denied = err.code === err.PERMISSION_DENIED;
        setGpsStatus(denied ? 'denied' : 'unavailable');
        showToast(
          denied
            ? lang === 'ar'
              ? 'يرجى السماح بصلاحية الموقع (Location) في المتصفح أو الهاتف لتحديد موقعك الحقيقي.'
              : 'Please allow Location permission in your browser/phone to show your real position.'
            : lang === 'ar'
            ? 'تعذّر التقاط إشارة GPS الآن — تأكد من تفعيل الموقع (Location) في الجهاز.'
            : 'Unable to acquire GPS fix — make sure device Location is enabled.'
        );
      },
      { enableHighAccuracy: true, timeout: 12000, maximumAge: 0 }
    );
  }, [demoMode, isNativeAndroid, lang, showToast]);

  // Web-preview-only simulated OBD2 stream if user explicitly connects a demo adapter outside Android
  useEffect(() => {
    if (demoMode || isNativeAndroid || obdState !== 'connected') return;

    const interval = window.setInterval(() => {
      elapsedRef.current += 0.25;
      const baseSpeed = Math.max(gps.gpsSpeedKmh, 0);
      const drivetrain = computeSagaDrivetrain(baseSpeed, 'city_cruise');
      const fuel = calculateFuelEfficiency(baseSpeed, drivetrain.throttlePct);
      const coolant = Math.round(90 + Math.sin(elapsedRef.current * 0.2) * 1.5);
      const battery = Number((14.2 + Math.sin(elapsedRef.current * 0.3) * 0.1).toFixed(1));
      setTelemetry({
        speedKmh: baseSpeed,
        rpm: drivetrain.rpm,
        coolantTempC: coolant,
        batteryVoltage: battery,
        gear: drivetrain.gear,
        throttlePct: drivetrain.throttlePct,
        fuelConsumptionLPer100Km: fuel.fuelConsumptionLPer100Km,
        fuelRateLPerHour: fuel.fuelRateLPerHour,
        source: 'obd2',
        rawPids: formatElm327RawPids(
          baseSpeed,
          drivetrain.rpm,
          coolant,
          battery,
          drivetrain.throttlePct
        ),
      });
    }, 300);

    return () => window.clearInterval(interval);
  }, [demoMode, isNativeAndroid, obdState, gps.gpsSpeedKmh]);

  // Live Trip Summary Accumulator + 5-Minute Continuous Stationary Auto-Trigger
  useEffect(() => {
    const now = Date.now();
    const deltaMs = Math.min(2000, Math.max(0, now - lastTripTickRef.current));
    lastTripTickRef.current = now;
    const deltaSec = deltaMs / 1000;

    if (telemetry.fuelConsumptionLPer100Km !== null && telemetry.speedKmh > 5) {
      fuelSumRef.current.totalL100 += telemetry.fuelConsumptionLPer100Km;
      fuelSumRef.current.samples += 1;
    }

    const liveAvgConsumptionL100 =
      fuelSumRef.current.samples > 0
        ? Number((fuelSumRef.current.totalL100 / fuelSumRef.current.samples).toFixed(1))
        : null;

    setTripStats((prev) => {
      const nextMaxRpm = Math.max(prev.maxRpm, telemetry.rpm);
      const nextMaxSpeed = Math.max(prev.maxSpeedKmh, telemetry.speedKmh);
      const nextAvgConsumption = liveAvgConsumptionL100 ?? prev.avgConsumptionL100;

      if (telemetry.speedKmh > 0) {
        stationarySinceRef.current = null;
        autoTriggeredForStopRef.current = false;

        const nextDistanceKm = prev.distanceKm + telemetry.speedKmh * (deltaSec / 3600);
        const nextMovingSeconds = prev.movingSeconds + deltaSec;
        const nextAvgSpeed =
          nextMovingSeconds > 0.5 ? nextDistanceKm / (nextMovingSeconds / 3600) : 0;

        return {
          ...prev,
          distanceKm: nextDistanceKm,
          movingSeconds: nextMovingSeconds,
          averageSpeedKmh: nextAvgSpeed,
          avgConsumptionL100: nextAvgConsumption,
          maxRpm: nextMaxRpm,
          maxSpeedKmh: nextMaxSpeed,
          stationarySeconds: 0,
        };
      }

      // Speed is 0 km/h — measure continuous stationary duration
      if (stationarySinceRef.current === null) {
        stationarySinceRef.current = now;
      }
      const stationaryMs = now - stationarySinceRef.current;
      const hasDriven = prev.distanceKm >= 0.05 || prev.movingSeconds >= 3;

      if (
        hasDriven &&
        !autoTriggeredForStopRef.current &&
        stationaryMs >= STATIONARY_TRIGGER_MS
      ) {
        autoTriggeredForStopRef.current = true;
        setTripModalInitialTab('current');
        setTripModalAutoTriggered(true);
        setTripModalOpen(true);
      }

      return {
        ...prev,
        avgConsumptionL100: nextAvgConsumption,
        maxRpm: nextMaxRpm,
        stationarySeconds: Math.floor(stationaryMs / 1000),
      };
    });
  }, [telemetry.speedKmh, telemetry.rpm, telemetry.fuelConsumptionLPer100Km]);

  // Radarbot-Style Speed Camera Approach Detection
  const activeRadarAlert: ActiveRadarAlert | null = useMemo(() => {
    if (!radarAlertsEnabled) return null;
    const detected = detectApproachingRadar(
      gps.lat,
      gps.lng,
      gps.heading,
      telemetry.speedKmh,
      radars,
      800
    );
    if (!detected) return null;
    const dismissedUntil = dismissedRadarIds[detected.radar.id] ?? 0;
    if (Date.now() < dismissedUntil) return null;
    return detected;
  }, [radarAlertsEnabled, gps.lat, gps.lng, gps.heading, telemetry.speedKmh, radars, dismissedRadarIds]);

  // Play Radarbot proximity beep when approaching a speed camera
  useEffect(() => {
    if (!activeRadarAlert || !overspeedBeep) return;
    const now = Date.now();
    const cooldownMs = activeRadarAlert.severity === 'danger' ? 4000 : 8500;
    if (now - lastRadarBeepRef.current > cooldownMs) {
      lastRadarBeepRef.current = now;
      playRadarProximityBeep(activeRadarAlert.severity === 'danger');
    }
  }, [activeRadarAlert, overspeedBeep]);

  // Over-speed Detection & Subtle Audio Alert (8s cooldown)
  const isOverSpeed =
    speedLimit.limitKmh !== null && telemetry.speedKmh > speedLimit.limitKmh;

  useEffect(() => {
    if (!isOverSpeed || !overspeedBeep || activeRadarAlert) return;
    const now = Date.now();
    if (now - lastChimeRef.current > 8000) {
      lastChimeRef.current = now;
      playOverSpeedChime();
    }
  }, [isOverSpeed, overspeedBeep, activeRadarAlert]);

  // Media Player State & Progress Ticker (real Phone Media Controller when Demo Mode is OFF)
  const activePlaylist = MEDIA_PLAYLISTS[musicSource];
  const currentTrack: MediaTrack = demoMode
    ? activePlaylist[trackIndex % activePlaylist.length]
    : {
        id: 'live-media-ctrl',
        source: musicSource,
        titleAr:
          musicSource === 'spotify'
            ? 'تحكم Spotify المباشر'
            : musicSource === 'ytmusic'
            ? 'تحكم YouTube Music المباشر'
            : 'صوت بلوتوث السيارة (A2DP)',
        titleEn:
          musicSource === 'spotify'
            ? 'Live Spotify Controller'
            : musicSource === 'ytmusic'
            ? 'Live YouTube Music Controller'
            : 'Car Bluetooth Audio (A2DP)',
        artistAr: 'أزرار التحكم تتصل بمشغل الصوت النشط في الهاتف',
        artistEn: 'Transport keys control your phone’s active media player',
        durationSec: 1,
        accent:
          musicSource === 'spotify'
            ? '#1DB954'
            : musicSource === 'ytmusic'
            ? '#FF0033'
            : '#0284C7',
      };

  useEffect(() => {
    if (!demoMode || !isPlaying) return;
    const timer = window.setInterval(() => {
      setTrackElapsedSec((prev) => {
        if (prev + 1 >= currentTrack.durationSec) {
          setTrackIndex((idx) => (idx + 1) % activePlaylist.length);
          return 0;
        }
        return prev + 1;
      });
    }, 1000);
    return () => window.clearInterval(timer);
  }, [demoMode, isPlaying, currentTrack.durationSec, activePlaylist.length]);

  // Handlers
  const handleSelectMusicSource = (source: MusicSource) => {
    setMusicSource(source);
    setTrackIndex(0);
    setTrackElapsedSec(0);
    setIsPlaying(true);
    const label =
      source === 'spotify' ? 'Spotify' : source === 'ytmusic' ? 'YouTube Music' : 'BT Audio';
    showToast(
      lang === 'ar' ? `تم التبديل إلى مصدر الصوت: ${label}` : `Switched audio source to ${label}`
    );
  };

  const handleOpenMusicApp = (source: MusicSource) => {
    setMusicSource(source);
    setTrackIndex(0);
    setMusicHubOpen(true);
  };

  const handleReportRadarHere = () => {
    const reportedLimit = speedLimit.limitKmh ?? 80;
    const newRadar: RadarLocation = {
      id: `user-${Date.now()}`,
      lat: gps.lat,
      lng: gps.lng,
      speedLimitKmh: reportedLimit,
      type: 'mobile',
      labelAr: `رادار مُبلّغ عنه · ${gps.roadNameAr}`,
      labelEn: `Reported Radar · ${gps.roadNameEn}`,
    };
    setRadars((prev) => [...prev, newRadar]);
    showToast(
      lang === 'ar'
        ? `تم تثبيت موقع رادار جديد (${reportedLimit} كم/س) على الخريطة`
        : `Pinned new speed camera alert (${reportedLimit} km/h) on map`
    );
  };

  const handleDismissRadar = (radarId: string) => {
    setDismissedRadarIds((prev) => ({
      ...prev,
      [radarId]: Date.now() + 120_000,
    }));
  };

  const handleResetTrip = () => {
    if (tripStats.distanceKm >= 0.05 || tripStats.movingSeconds >= 3) {
      const avgFuel =
        fuelSumRef.current.samples > 0
          ? Number((fuelSumRef.current.totalL100 / fuelSumRef.current.samples).toFixed(1))
          : 6.8;
      const entry: TripHistoryEntry = {
        id: `trip-${Date.now()}`,
        endedAt: Date.now(),
        distanceKm: Number(tripStats.distanceKm.toFixed(2)),
        movingSeconds: Math.round(tripStats.movingSeconds),
        averageSpeedKmh: Number(tripStats.averageSpeedKmh.toFixed(1)),
        maxSpeedKmh: tripStats.maxSpeedKmh,
        maxRpm: tripStats.maxRpm,
        avgConsumptionL100: avgFuel,
        routeNameAr: gps.roadNameAr || 'رحلة بروتون ساجا',
        routeNameEn: gps.roadNameEn || 'Proton Saga Trip',
      };
      setTripHistory((prev) => [entry, ...prev].slice(0, 30));
    }

    setTripStats(createEmptyTrip());
    fuelSumRef.current = { totalL100: 0, samples: 0 };
    stationarySinceRef.current = null;
    autoTriggeredForStopRef.current = false;
    setTripModalOpen(false);
    showToast(t.tripSummary.tripResetToast);
  };

  const handleDeleteHistoryItem = (id: string) => {
    setTripHistory((prev) => prev.filter((item) => item.id !== id));
  };

  const handleClearTripHistory = () => {
    setTripHistory([]);
    showToast(lang === 'ar' ? 'تم مسح سجل الرحلات' : 'Trip history cleared');
  };

  const handleChangeCallRoute = (route: CallRoutingMode) => {
    setCallRoute(route);
    showToast(
      route === 'android_auto'
        ? lang === 'ar'
          ? 'تم تحويل المكالمات إلى Android Auto مع إبقاء لوحة القيادة نشطة'
          : 'Calls routed to Android Auto · Dashboard kept alive in background'
        : lang === 'ar'
        ? 'تم تفعيل الرد عبر شريط لوحة القيادة العلوي (منع إغلاق التطبيق)'
        : 'Calls routed through Dashboard Overlay · Anti-Force-Close active'
    );
  };

  const handleAnswerCall = (route: CallRoutingMode) => {
    setCallRoute(route);
    setIncomingCall((prev) =>
      prev ? { ...prev, status: 'connected', startedAt: Date.now() } : null
    );
    showToast(
      route === 'android_auto'
        ? lang === 'ar'
          ? 'تم الرد عبر Android Auto HFP · التطبيق محمي من الإغلاق'
          : 'Answered via Android Auto HFP · Foreground Keep-Alive active'
        : lang === 'ar'
        ? 'تم الرد من شريط لوحة القيادة دون مقاطعة الخريطة'
        : 'Answered via Dashboard Overlay without leaving Cockpit'
    );
  };

  const handleSwitchViewMode = useCallback((nextMode: 'companion' | 'cockpit') => {
    setViewMode(nextMode);
    getNativeBridge()?.setScreenMode?.(nextMode);
  }, []);

  const handleSendLogs = useCallback(() => {
    const bridge = getNativeBridge();
    const webSummary = `Mode=${viewMode} | Demo=${demoMode} | GPS=${gps.locked ? `${gps.lat.toFixed(4)},${gps.lng.toFixed(4)}` : 'unlocked'} | OBD=${obdState} | USB=${linkStatus.cableConnected} (${linkStatus.accessoryManufacturer} ${linkStatus.accessoryModel}) | AA_Server_5277=${linkStatus.serverRunning}`;
    if (bridge?.shareDiagnosticLogs) {
      bridge.shareDiagnosticLogs(webSummary);
      return;
    }
    if (navigator.clipboard?.writeText) {
      navigator.clipboard.writeText(webSummary).catch(() => undefined);
    }
    showToast(
      lang === 'ar'
        ? 'تم نسخ سجلات فحص الاتصال للحافظة'
        : 'Diagnostic connection logs copied to clipboard'
    );
  }, [demoMode, gps.lat, gps.lng, gps.locked, lang, linkStatus, obdState, showToast, viewMode]);

  const handleToggleDemoMode = (enabled: boolean) => {
    setDemoMode(enabled);
    if (enabled) {
      setObdState('demo');
      setRadars(KNOWN_RADAR_LOCATIONS);
      showToast(
        lang === 'ar'
          ? 'تم تفعيل وضع المحاكاة التجريبية (بيانات افتراضية للاختبار)'
          : 'Demo Mode enabled (simulated test data)'
      );
    } else {
      setObdState('disconnected');
      setTelemetry(createParkedTelemetry());
      setRadars([]);
      setSpeedLimit({ limitKmh: null, source: 'unknown', lastUpdated: Date.now() });
      showToast(
        lang === 'ar'
          ? 'تم إيقاف المحاكاة — العرض الآن ببيانات GPS و OBD2 الحقيقية فقط'
          : 'Demo Mode OFF — showing real GPS / OBD2 hardware data only'
      );
    }
  };

  const handleConnectObdDevice = (device: ObdDevice) => {
    setDemoMode(false);
    setSelectedObdDeviceId(device.id);
    setObdState('connecting');
    showToast(
      lang === 'ar'
        ? `جاري الاتصال بمحول ${device.name} (ATZ · ATE0 · ATSP0)...`
        : `Connecting to ${device.name} (ATZ · ATE0 · ATSP0)...`
    );

    const bridge = getNativeBridge();
    if (bridge?.connectObd2) {
      bridge.connectObd2(device.mac);
      return;
    }

    // Browser preview fallback
    window.setTimeout(() => {
      setObdState('connected');
      showToast(
        lang === 'ar'
          ? `تم الاتصال بمحول ${device.name}`
          : `Connected to ${device.name} via SPP`
      );
    }, 900);
  };

  const handleDisconnectObd = () => {
    getNativeBridge()?.disconnectObd2?.();
    setSelectedObdDeviceId(null);
    setObdState('disconnected');
    setTelemetry((prev) => ({
      ...createParkedTelemetry(),
      speedKmh: gps.locked ? gps.gpsSpeedKmh : 0,
      gear:
        gps.locked && gps.gpsSpeedKmh > 0
          ? computeSagaDrivetrain(gps.gpsSpeedKmh, 'city_cruise').gear
          : 'P',
      source: 'gps',
      rawPids: prev.source === 'obd2' ? createParkedTelemetry().rawPids : prev.rawPids,
    }));
    showToast(
      lang === 'ar'
        ? 'تم قطع اتصال OBD2 — العرض الآن عبر GPS الحقيقي فقط'
        : 'OBD2 disconnected — fell back to real GPS speed'
    );
  };

  const handleNavigateDestination = (destName: string, queryUrl: string) => {
    setBrowserStartUrl(queryUrl);
    showToast(
      lang === 'ar'
        ? `تم إرسال وجهة «${destName}» إلى خرائط جوجل`
        : `Navigation intent launched for "${destName}"`
    );
  };

  const handleSimulateIncomingCall = () => {
    setIncomingCall({
      active: true,
      status: 'ringing',
      callerName: lang === 'ar' ? 'محمد سامي' : 'Mohamed Samy',
      callerNumber: '+20 100 784 2219',
      startedAt: Date.now(),
      muted: false,
    });
  };

  const handlePlaceCall = (name: string, number: string) => {
    setIncomingCall({
      active: true,
      status: 'connected',
      callerName: name,
      callerNumber: number,
      startedAt: Date.now(),
      muted: false,
    });
  };

  const handleRequestPermission = (id: string) => {
    setPermissions((prev) =>
      prev.map((p) => (p.id === id ? { ...p, granted: !p.granted } : p))
    );
  };

  // Notifications: TTS Read Aloud, Voice-to-Text / Voice-Note Reply, & Simulate New Arrival
  const handleReadNotificationAloud = useCallback(
    (item: CarNotification) => {
      const sender = lang === 'ar' ? item.senderAr : item.senderEn;
      const msg = lang === 'ar' ? item.messageAr : item.messageEn;
      const spoken =
        lang === 'ar'
          ? `رسالة من ${sender}: ${msg}`
          : `Message from ${sender}: ${msg}`;

      if (typeof window !== 'undefined' && 'speechSynthesis' in window) {
        try {
          window.speechSynthesis.cancel();
          const utter = new SpeechSynthesisUtterance(spoken);
          utter.lang = lang === 'ar' ? 'ar-EG' : 'en-US';
          utter.rate = 1.0;
          window.speechSynthesis.speak(utter);
        } catch {
          // fallback to toast
        }
      }
      showToast(lang === 'ar' ? `جاري القراءة الصوتية: ${sender}` : `Reading aloud: ${sender}`);
    },
    [lang, showToast]
  );

  const handleMarkNotificationRead = useCallback((id: string) => {
    setNotifications((prev) => prev.map((n) => (n.id === id ? { ...n, unread: false } : n)));
  }, []);

  const handleMarkAllNotificationsRead = useCallback(() => {
    setNotifications((prev) => prev.map((n) => ({ ...n, unread: false })));
    setBannerNotification(null);
  }, []);

  const handleSendNotificationReply = useCallback(
    (notificationId: string, reply: NotificationReply) => {
      const bridge = getNativeBridge();
      if (bridge?.replyToNotification && reply.text) {
        bridge.replyToNotification(notificationId, reply.text);
      }
      setNotifications((prev) =>
        prev.map((n) =>
          n.id === notificationId
            ? { ...n, unread: false, replies: [...n.replies, reply] }
            : n
        )
      );
      showToast(
        reply.mode === 'voice_note'
          ? lang === 'ar'
            ? 'تم إرسال الرد الصوتي المسجل بنجاح'
            : 'Voice note reply sent'
          : lang === 'ar'
          ? 'تم إرسال رد الصوت إلى نص بنجاح'
          : 'Voice-to-text reply sent'
      );
    },
    [lang, showToast]
  );

  const handleSimulateIncomingNotification = useCallback(() => {
    const samples: Array<Omit<CarNotification, 'id' | 'receivedAt' | 'unread' | 'replies'>> = [
      {
        app: 'whatsapp',
        senderAr: 'كريم عادل',
        senderEn: 'Karim Adel',
        messageAr: 'الزحام خفيف على محور المشير الآن، تقدر تطلع من المخرج الثاني.',
        messageEn: 'Traffic is light on El Moshir Axis now, take the second exit.',
      },
      {
        app: 'telegram',
        senderAr: 'نور حسن',
        senderEn: 'Nour Hassan',
        messageAr: 'هل وصلت للموقف؟ أنا بانتظارك عند المدخل الرئيسي.',
        messageEn: 'Did you reach the parking lot? Waiting near the main entrance.',
      },
      {
        app: 'messages',
        senderAr: 'المنزل',
        senderEn: 'Home',
        messageAr: 'العشاء جاهز، أخبرني متى تصل بالسلامة.',
        messageEn: 'Dinner is ready — let me know your ETA safely.',
      },
    ];
    const picked = samples[Math.floor(Math.random() * samples.length)];
    const created: CarNotification = {
      ...picked,
      id: `notif-${Date.now()}`,
      receivedAt: Date.now(),
      unread: true,
      replies: [],
    };
    setNotifications((prev) => [created, ...prev]);
    setBannerNotification(created);
    if (notifBannerTimerRef.current) window.clearTimeout(notifBannerTimerRef.current);
    notifBannerTimerRef.current = window.setTimeout(() => {
      setBannerNotification(null);
    }, 9000);
  }, []);

  // Auto-Detection Connection Self-Heal Handler
  const handleFixConnectionIssue = useCallback(
    (issue: ConnectionIssue) => {
      switch (issue.fixAction) {
        case 'fix_usb_link':
          setCarLinkState('connected_usb');
          showToast(
            lang === 'ar'
              ? 'تمت إعادة تهيئة ربط USB AOA مع شاشة Proton Saga بنجاح'
              : 'USB AOA head-unit handshake restored successfully'
          );
          break;
        case 'reconnect_obd':
          setObdState('connecting');
          window.setTimeout(() => {
            setObdState('connected');
            showToast(
              lang === 'ar'
                ? 'تم إعادة الاتصال بمحول ELM327 OBD2 تلقائياً'
                : 'ELM327 OBD2 adapter reconnected automatically'
            );
          }, 700);
          break;
        case 'retry_gps':
          setGps((prev) => ({ ...prev, locked: true, accuracyMeters: 5 }));
          showToast(
            lang === 'ar' ? 'تمت استعادة إشارة الأقمار الصناعية GPS' : 'GPS satellite lock restored'
          );
          break;
        case 'grant_permissions':
          setPermissions((prev) => prev.map((p) => ({ ...p, granted: true })));
          showToast(
            lang === 'ar'
              ? 'تم منح جميع الصلاحيات المطلوبة للتطبيق'
              : 'All required Android permissions granted'
          );
          break;
        case 'open_tutorial':
          setDiagnosticsOpen(false);
          setSetupTutorialOpen(true);
          break;
        default:
          break;
      }
    },
    [lang, showToast]
  );

  const handleSimulateConnectionFault = useCallback(
    (fault: 'carbitlink_conflict' | 'cable_charge_only' | 'obd_drop' | 'clear') => {
      if (fault === 'clear') {
        setCarLinkState('connected_usb');
        setGps((prev) => ({ ...prev, locked: true, accuracyMeters: 4 }));
        setPermissions((prev) => prev.map((p) => ({ ...p, granted: true })));
        if (!demoMode) setObdState('connected');
        showToast(
          lang === 'ar' ? 'تم استعادة جميع الاتصالات بنجاح' : 'All connection channels restored'
        );
        return;
      }
      if (fault === 'carbitlink_conflict') {
        setCarLinkState('carbitlink_conflict');
        showToast(
          lang === 'ar'
            ? 'تم اكتشاف تعارض فتح تلقائي مع CarbitLink'
            : 'Auto-detected CarbitLink default launch conflict'
        );
      } else if (fault === 'cable_charge_only') {
        setCarLinkState('cable_charge_only');
        showToast(
          lang === 'ar'
            ? 'تم اكتشاف كابل USB للشحن فقط بدون نقل بيانات'
            : 'Auto-detected charge-only USB cable fault'
        );
      } else if (fault === 'obd_drop') {
        setDemoMode(false);
        setObdState('disconnected');
        showToast(
          lang === 'ar'
            ? 'تم اكتشاف انقطاع محول ELM327 OBD2'
            : 'Auto-detected ELM327 OBD2 disconnection'
        );
      }
    },
    [demoMode, lang, showToast]
  );

  const handleVoiceCommand = useCallback(
    (rawTranscript: string): { matched: boolean; reply: string } => {
      const text = rawTranscript.toLowerCase().trim();
      const tempMatch = text.match(/\b(1[6-9]|2[0-8])\b/);

      if (text.includes('spotify') || text.includes('سبوتيفاي')) {
        setMusicSource('spotify');
        setTrackIndex(0);
        setIsPlaying(true);
        const reply = lang === 'ar' ? 'تم تشغيل Spotify' : 'Playing Spotify';
        showToast(reply);
        return { matched: true, reply };
      }

      if (text.includes('youtube music') || text.includes('يوتيوب ميوزك')) {
        setMusicSource('ytmusic');
        setTrackIndex(0);
        setIsPlaying(true);
        const reply = lang === 'ar' ? 'تم تشغيل YouTube Music' : 'Playing YouTube Music';
        showToast(reply);
        return { matched: true, reply };
      }

      if (text.includes('youtube') || text.includes('يوتيوب')) {
        setActiveTab('youtube');
        const reply = lang === 'ar' ? 'تم فتح يوتيوب' : 'Opened YouTube';
        showToast(reply);
        return { matched: true, reply };
      }

      if (
        (text.includes('climate') ||
          text.includes('temp') ||
          text.includes('ac') ||
          text.includes('تكييف') ||
          text.includes('درجة') ||
          text.includes('حرارة')) &&
        tempMatch
      ) {
        const nextTemp = Number(tempMatch[1]);
        setClimate((prev) => ({ ...prev, tempC: nextTemp, acOn: true, fanSpeed: Math.max(2, prev.fanSpeed) }));
        const reply =
          lang === 'ar'
            ? `تم ضبط التكييف على ${nextTemp}°C`
            : `Cabin climate set to ${nextTemp}°C`;
        showToast(reply);
        return { matched: true, reply };
      }

      if (text.includes('climate') || text.includes('تكييف') || text.includes('مكيف')) {
        setClimateOpen(true);
        const reply = lang === 'ar' ? 'تم فتح لوحة التكييف' : 'Opened Cabin Climate';
        return { matched: true, reply };
      }

      if (text.includes('radar') || text.includes('رادار')) {
        handleReportRadarHere();
        const reply = lang === 'ar' ? 'تم تثبيت تنبيه رادار جديد في موقعك' : 'Pinned new speed camera alert';
        return { matched: true, reply };
      }

      if (text.includes('trip') || text.includes('رحل') || text.includes('سجل')) {
        setTripModalInitialTab('history');
        setTripModalAutoTriggered(false);
        setTripModalOpen(true);
        const reply = lang === 'ar' ? 'تم فتح سجل الرحلات' : 'Opened Trip History';
        return { matched: true, reply };
      }

      if (text.includes('android auto') || text.includes('carbit') || text.includes('أندرويد أوتو') || text.includes('كاربت')) {
        setAndroidAutoOpen(true);
        const reply = lang === 'ar' ? 'تم فتح ربط Android Auto و CarbitLink' : 'Opened Android Auto & CarbitLink';
        return { matched: true, reply };
      }

      if (text.includes('call') || text.includes('اتصل') || text.includes('مكالم')) {
        if (incomingCall?.active && incomingCall.status === 'ringing') {
          handleAnswerCall(callRoute);
          return { matched: true, reply: lang === 'ar' ? 'تم الرد على المكالمة' : 'Call answered' };
        }
        handlePlaceCall(lang === 'ar' ? 'المنزل' : 'Home', '+20 100 245 8810');
        const reply = lang === 'ar' ? 'جاري الاتصال بالمنزل...' : 'Calling Home...';
        return { matched: true, reply };
      }

      if (text.includes('next') || text.includes('التالي')) {
        setTrackIndex((i) => (i + 1) % activePlaylist.length);
        setTrackElapsedSec(0);
        const reply = lang === 'ar' ? 'تم الانتقال للمقطع التالي' : 'Skipped to next track';
        showToast(reply);
        return { matched: true, reply };
      }

      if (text.includes('pause') || text.includes('stop') || text.includes('إيقاف')) {
        setIsPlaying(false);
        const reply = lang === 'ar' ? 'تم إيقاف الصوت مؤقتاً' : 'Media paused';
        showToast(reply);
        return { matched: true, reply };
      }

      if (text.includes('play') || text.includes('شغل')) {
        setIsPlaying(true);
        const reply = lang === 'ar' ? 'تم استئناف التشغيل' : 'Resumed playback';
        showToast(reply);
        return { matched: true, reply };
      }

      if (text.includes('volume up') || text.includes('ارفع الصوت')) {
        setVolume((v) => Math.min(100, v + 15));
        const reply = lang === 'ar' ? 'تم رفع مستوى الصوت' : 'Volume increased';
        showToast(reply);
        return { matched: true, reply };
      }

      if (text.includes('volume down') || text.includes('اخفض الصوت')) {
        setVolume((v) => Math.max(0, v - 15));
        const reply = lang === 'ar' ? 'تم خفض مستوى الصوت' : 'Volume decreased';
        showToast(reply);
        return { matched: true, reply };
      }

      if (
        text.includes('theme') ||
        text.includes('dark') ||
        text.includes('light') ||
        text.includes('night') ||
        text.includes('day') ||
        text.includes('ليلي') ||
        text.includes('نهاري')
      ) {
        const target =
          text.includes('light') || text.includes('day') || text.includes('نهاري')
            ? 'light'
            : text.includes('dark') || text.includes('night') || text.includes('ليلي')
            ? 'dark'
            : theme === 'dark'
            ? 'light'
            : 'dark';
        setTheme(target);
        const reply =
          target === 'dark'
            ? lang === 'ar'
              ? 'تم التبديل للوضع الليلي'
              : 'Switched to OLED Night Mode'
            : lang === 'ar'
            ? 'تم التبديل للوضع النهاري'
            : 'Switched to Daylight Mode';
        showToast(reply);
        return { matched: true, reply };
      }

      if (text.includes('notification') || text.includes('message') || text.includes('إشعار') || text.includes('رسائ') || text.includes('رسال')) {
        setNotificationsOpen(true);
        const reply = lang === 'ar' ? 'تم فتح مركز الإشعارات والرد الصوتي' : 'Opened Notifications & Voice Reply';
        return { matched: true, reply };
      }

      if (text.includes('tutorial') || text.includes('setup') || text.includes('شرح') || text.includes('إعداد')) {
        setSetupTutorialOpen(true);
        const reply = lang === 'ar' ? 'تم فتح دليل الإعداد خطوة بخطوة' : 'Opened First-Time Setup Tutorial';
        return { matched: true, reply };
      }

      if (text.includes('diagnos') || text.includes('connection') || text.includes('فحص') || text.includes('اتصال')) {
        setDiagnosticsOpen(true);
        const reply = lang === 'ar' ? 'تم فتح فحص مشاكل الاتصال التلقائي' : 'Opened Connection Auto-Diagnostics';
        return { matched: true, reply };
      }

      if (text.includes('home') || text.includes('map') || text.includes('خريط') || text.includes('المنزل')) {
        setActiveTab('cockpit');
        if (text.includes('full') || text.includes('google') || text.includes('ملء') || text.includes('جوجل')) {
          setMapFullscreen(true);
          const reply = lang === 'ar' ? 'تم فتح خرائط جوجل بملء الشاشة' : 'Opened Full-Screen Google Maps';
          showToast(reply);
          return { matched: true, reply };
        }
        const reply = lang === 'ar' ? 'تم فتح الخريطة وغرفة القيادة' : 'Opened Cockpit Map';
        showToast(reply);
        return { matched: true, reply };
      }

      return {
        matched: false,
        reply:
          lang === 'ar'
            ? 'لم يتم التعرف على الأمر — جرّب «شغل سبوتيفاي» أو «اضبط التكييف على 20»'
            : 'Command not recognized — try "Play Spotify" or "Set climate to 20"',
      };
    },
    [activePlaylist.length, callRoute, incomingCall, lang, showToast, theme]
  );

  const trackProgressPct = demoMode
    ? Math.min(100, Math.round((trackElapsedSec / currentTrack.durationSec) * 100))
    : 0;

  if (viewMode === 'companion') {
    return (
      <>
        <PhoneCompanionView
          lang={lang}
          linkStatus={linkStatus}
          obdState={obdState}
          gpsLocked={gps.locked}
          onToggleLang={() => setLang((prev) => (prev === 'ar' ? 'en' : 'ar'))}
          onOpenCarCockpit={() => handleSwitchViewMode('cockpit')}
          onLaunchCarbitLink={() => {
            const launched = getNativeBridge()?.launchCarbitLink?.();
            showToast(
              launched
                ? lang === 'ar'
                  ? 'جاري فتح CarbitLink لعرض الشاشة على السيارة...'
                  : 'Opening CarbitLink for car screen mirroring...'
                : lang === 'ar'
                ? 'تأكد من تثبيت تطبيق CarbitLink EasyConnection على الهاتف'
                : 'Install CarbitLink EasyConnection on your phone to mirror to the stock screen'
            );
          }}
          onLaunchAndroidAuto={() => {
            getNativeBridge()?.launchAndroidAuto?.();
            showToast(
              lang === 'ar'
                ? 'افتح Android Auto ← وضع المطور ← تشغيل خادم الوحدة الرئيسية (5277)'
                : 'Open Android Auto → Developer settings → Start Head Unit Server (5277)'
            );
          }}
          onDisconnect={() => {
            handleDisconnectObd();
            setCarLinkState('disconnected');
            showToast(
              lang === 'ar' ? 'تم قطع الاتصال بنجاح' : 'Disconnected'
            );
          }}
          onRefreshStatus={() => {
            getNativeBridge()?.refreshLinkStatus?.();
            refreshPairedObdDevices();
            showToast(
              lang === 'ar'
                ? 'تم فحص حالة SERVER و CABLE و GPS'
                : 'Refreshed SERVER, CABLE & GPS status'
            );
          }}
          onSendLogs={handleSendLogs}
          onOpenTutorial={() => setSetupTutorialOpen(true)}
          onOpenDiagnostics={() => setDiagnosticsOpen(true)}
        />

        <FirstSetupTutorialModal
          open={setupTutorialOpen}
          lang={lang}
          onComplete={() => {
            try {
              window.localStorage.setItem(SETUP_COMPLETED_STORAGE_KEY, '1');
            } catch {
              // ignore
            }
            setSetupTutorialOpen(false);
          }}
          onOpenDiagnostics={() => {
            setSetupTutorialOpen(false);
            setDiagnosticsOpen(true);
          }}
          onClose={() => setSetupTutorialOpen(false)}
        />

        <ConnectionDiagnosticsModal
          open={diagnosticsOpen}
          lang={lang}
          issues={connectionIssues}
          carLinkState={carLinkState}
          obdState={obdState}
          demoMode={demoMode}
          gps={gps}
          online={isOnline}
          permissions={permissions}
          onFixIssue={handleFixConnectionIssue}
          onSimulateFault={handleSimulateConnectionFault}
          onOpenTutorial={() => {
            setDiagnosticsOpen(false);
            setSetupTutorialOpen(true);
          }}
          onClose={() => setDiagnosticsOpen(false)}
        />

        {toastMessage && (
          <div
            role="status"
            className="fixed bottom-6 inset-x-4 z-50 flex justify-center pointer-events-none"
          >
            <div className="px-5 py-2.5 rounded-2xl bg-teal-400 text-[#051412] text-sm font-extrabold shadow-xl">
              {toastMessage}
            </div>
          </div>
        )}
      </>
    );
  }

  return (
    <div
      className="h-screen w-screen overflow-hidden flex flex-col liquid-backdrop text-slate-900 dark:text-slate-50 transition-colors duration-200"
      style={{ fontSize: `${Math.round(uiScale * 100)}%` }}
    >
      {/* Floating Non-Disruptive Top Incoming/Active Call Banner */}
      <IncomingCallBanner
        call={incomingCall}
        lang={lang}
        t={t}
        callRoute={callRoute}
        onChangeCallRoute={handleChangeCallRoute}
        onAnswer={handleAnswerCall}
        onDecline={() => setIncomingCall(null)}
        onToggleMute={() =>
          setIncomingCall((prev) => (prev ? { ...prev, muted: !prev.muted } : null))
        }
      />

      {/* Radarbot-Style Approaching Speed Camera Alert Banner */}
      {!incomingCall?.active && (
        <RadarAlertBanner
          alert={activeRadarAlert}
          lang={lang}
          onDismiss={handleDismissRadar}
        />
      )}

      {/* Non-Disruptive Top Incoming Message Notification Banner (Read Aloud + Voice Reply) */}
      {!incomingCall?.active && !activeRadarAlert && (
        <NotificationBanner
          notification={bannerNotification}
          lang={lang}
          onReadAloud={handleReadNotificationAloud}
          onReply={(item) => {
            setBannerNotification(null);
            setSelectedNotificationId(item.id);
            handleMarkNotificationRead(item.id);
            setNotificationsOpen(true);
          }}
          onDismiss={() => setBannerNotification(null)}
        />
      )}

      {/* Google Maps Platform Case A Demo Quota Defense Banner */}
      {gmpQuotaExceeded && (
        <div className="bg-amber-50 border-b border-amber-200 text-amber-900 px-4 py-2.5 text-xs md:text-sm text-center sticky top-0 z-50 shadow-sm shrink-0">
          <span>
            Google Maps Platform quota reached. If you are the app owner, visit{' '}
            <a
              href="https://developers.google.com/maps/ai/ai-studio?utm_campaign=gmp_mcp_codeassist_v1_aistudio#quota_exceeded_errors"
              target="_blank"
              rel="noopener noreferrer"
              className="underline font-semibold text-amber-950 hover:text-amber-800"
            >
              maps developer site
            </a>{' '}
            for instructions to update your account.
          </span>
        </div>
      )}

      {/* Slim Non-Overlapping Top Vehicle Status Strip (Clock, Connection Health, Climate, Trips, Alerts, Theme, Voice) */}
      <CarStatusBar
        lang={lang}
        t={t}
        theme={theme}
        onToggleTheme={() => setTheme((prev) => (prev === 'dark' ? 'light' : 'dark'))}
        gpsLocked={gps.locked}
        obdState={obdState}
        cabinTempC={climate.tempC}
        unreadNotificationsCount={unreadNotificationsCount}
        connectionIssueCount={connectionIssues.length}
        onGoHome={() => {
          setActiveTab('cockpit');
          setMapFullscreen(false);
        }}
        onOpenClimate={() => setClimateOpen(true)}
        onOpenTripHistory={() => {
          setTripModalInitialTab('history');
          setTripModalAutoTriggered(false);
          setTripModalOpen(true);
        }}
        onOpenNotifications={() => setNotificationsOpen(true)}
        onOpenDiagnostics={() => setDiagnosticsOpen(true)}
        onOpenVoice={() => setVoiceOpen(true)}
      />

      {/* Spacious 7-Inch Apple CarPlay Stage */}
      <main className="flex-1 min-h-0 w-full px-3 py-2.5 overflow-hidden">
        {activeTab === 'cockpit' && (
          <div className="h-full w-full flex flex-col md:flex-row gap-3 overflow-hidden">
            {/* Primary Panel (52% CarPlay Split, or 100% in Google Maps Full-Screen Mode) */}
            <div
              className={
                mapFullscreen
                  ? 'w-full h-full min-h-0 flex-1'
                  : 'md:w-[52%] h-[46%] md:h-full min-h-0 shrink-0'
              }
            >
              <LiveMapPanel
                gps={gps}
                gpsStatus={gpsStatus}
                theme={theme}
                lang={lang}
                t={t}
                radars={radars}
                activeRadarId={activeRadarAlert?.radar.id ?? null}
                isFullscreen={mapFullscreen}
                speedKmh={telemetry.speedKmh}
                speedLimitKmh={speedLimit.limitKmh}
                isOverSpeed={isOverSpeed}
                onToggleFullscreen={() => setMapFullscreen((prev) => !prev)}
                onRequestLiveGps={handleRequestLiveGps}
                onReportRadar={handleReportRadarHere}
                onNavigateDestination={handleNavigateDestination}
                onShowToast={showToast}
              />
            </div>

            {!mapFullscreen && (
              /* Secondary Panel (48%): Unified Speedometer + Proton Saga OBD2 Cluster + Oversized CarPlay Media Tile */
              <div className="md:w-[48%] h-[54%] md:h-full min-h-0 flex-1">
                <SpeedometerMediaPanel
                  telemetry={telemetry}
                  speedLimit={speedLimit}
                  obdState={obdState}
                  isOverSpeed={isOverSpeed}
                  lang={lang}
                  t={t}
                  musicSource={musicSource}
                  currentTrack={currentTrack}
                  isPlaying={isPlaying}
                  trackProgressPct={trackProgressPct}
                  volume={volume}
                  onSelectMusicSource={handleSelectMusicSource}
                  onOpenMusicHub={() => setMusicHubOpen(true)}
                  onPlayPause={() => {
                    getNativeBridge()?.dispatchMediaKeyCode?.(85);
                    setIsPlaying((p) => !p);
                  }}
                  onPrevTrack={() => {
                    getNativeBridge()?.dispatchMediaKeyCode?.(88);
                    setTrackIndex((i) => (i - 1 + activePlaylist.length) % activePlaylist.length);
                    setTrackElapsedSec(0);
                  }}
                  onNextTrack={() => {
                    getNativeBridge()?.dispatchMediaKeyCode?.(87);
                    setTrackIndex((i) => (i + 1) % activePlaylist.length);
                    setTrackElapsedSec(0);
                  }}
                  onVolumeChange={(delta) => {
                    getNativeBridge()?.adjustVolume?.(delta > 0);
                    setVolume((v) => Math.max(0, Math.min(100, v + delta)));
                  }}
                />
              </div>
            )}
          </div>
        )}

        {activeTab === 'youtube' && (
          <YouTubeScreen
            lang={lang}
            t={t}
            onLaunchNativeYouTube={() => {
              const launched = getNativeBridge()?.launchPackage?.('com.google.android.youtube');
              showToast(
                launched
                  ? lang === 'ar'
                    ? 'جاري فتح تطبيق YouTube الحقيقي على الهاتف...'
                    : 'Launching real YouTube app on phone...'
                  : lang === 'ar'
                  ? 'افتح تطبيق YouTube مباشرة من هاتف أندرويد أو استخدم زر الفتح الخارجي'
                  : 'Open YouTube natively on Android or use Open Externally'
              );
            }}
            onShowToast={showToast}
          />
        )}

        {activeTab === 'browser' && (
          <BrowserScreen lang={lang} t={t} initialUrl={browserStartUrl} />
        )}

        {activeTab === 'apps' && (
          <AppsScreen
            lang={lang}
            t={t}
            onSelectTab={setActiveTab}
            onOpenAndroidAuto={() => setAndroidAutoOpen(true)}
            onOpenMusicApp={handleOpenMusicApp}
            onPlaceCall={handlePlaceCall}
            onSimulateIncomingCall={handleSimulateIncomingCall}
            onShowToast={showToast}
          />
        )}

        {activeTab === 'settings' && (
          <SettingsScreen
            lang={lang}
            t={t}
            theme={theme}
            uiScale={uiScale}
            demoMode={demoMode}
            scenario={scenario}
            manualSpeedKmh={manualSpeedKmh}
            manualLimitKmh={manualLimitKmh}
            overspeedBeep={overspeedBeep}
            radarAlertsEnabled={radarAlertsEnabled}
            obdState={obdState}
            selectedObdDeviceId={selectedObdDeviceId}
            pairedObdDevices={pairedObdDevices}
            autoReconnect={autoReconnect}
            telemetry={telemetry}
            permissions={permissions}
            callRoute={callRoute}
            onSetLang={setLang}
            onSetTheme={setTheme}
            onSetUiScale={setUiScale}
            onToggleDemoMode={handleToggleDemoMode}
            onSetScenario={setScenario}
            onSetManualSpeed={setManualSpeedKmh}
            onSetManualLimit={setManualLimitKmh}
            onToggleOverspeedBeep={() => setOverspeedBeep((b) => !b)}
            onToggleRadarAlerts={() => setRadarAlertsEnabled((r) => !r)}
            onConnectObdDevice={handleConnectObdDevice}
            onDisconnectObd={handleDisconnectObd}
            onRefreshObdDevices={() => {
              refreshPairedObdDevices();
              const bridge = getNativeBridge();
              if (bridge && pairedObdDevices.length === 0) {
                bridge.openBluetoothSettings?.();
              }
              showToast(
                lang === 'ar'
                  ? 'تم تحديث قائمة أجهزة البلوتوث المقترنة'
                  : 'Refreshed paired Bluetooth devices'
              );
            }}
            onToggleAutoReconnect={() => setAutoReconnect((r) => !r)}
            onRequestPermission={(id) => {
              const bridge = getNativeBridge();
              if (id === 'notif' && bridge?.openNotificationListenerSettings) {
                bridge.openNotificationListenerSettings();
              } else if ((id === 'bt_connect' || id === 'bt_scan') && bridge?.openBluetoothSettings) {
                bridge.openBluetoothSettings();
              }
              handleRequestPermission(id);
            }}
            onSetCallRoute={handleChangeCallRoute}
            onSimulateIncomingCall={handleSimulateIncomingCall}
            onSimulateNotification={handleSimulateIncomingNotification}
            onOpenTutorial={() => setSetupTutorialOpen(true)}
            onOpenDiagnostics={() => setDiagnosticsOpen(true)}
            connectionIssueCount={connectionIssues.length}
            onPreviewTripSummary={() => {
              setTripModalInitialTab('current');
              setTripModalAutoTriggered(false);
              setTripModalOpen(true);
            }}
            onOpenKotlinModal={() => setKotlinModalOpen(true)}
          />
        )}
      </main>

      {/* Spacious Bottom Apple CarPlay / Android Auto App Bar (Home, Maps, Android Auto, YouTube, Music, Phone, Browser, Settings) */}
      <CarPlayDock
        activeTab={activeTab}
        isMapFullscreen={mapFullscreen}
        onSelectTab={(tab) => {
          setActiveTab(tab);
          setMapFullscreen(false);
        }}
        onOpenMapsFullscreen={() => {
          setActiveTab('cockpit');
          setMapFullscreen(true);
        }}
        lang={lang}
        t={t}
        musicSource={musicSource}
        hasActiveCall={Boolean(incomingCall?.active)}
        onOpenMusicHub={() => setMusicHubOpen(true)}
        onOpenAndroidAuto={() => setAndroidAutoOpen(true)}
      />

      {/* Trip Summary & Trip History Modal (Auto-triggered after 5 mins at 0 km/h or opened from dock) */}
      <TripSummaryModal
        open={tripModalOpen}
        autoTriggered={tripModalAutoTriggered}
        initialTab={tripModalInitialTab}
        lang={lang}
        stats={tripStats}
        history={tripHistory}
        currentRouteName={lang === 'ar' ? gps.roadNameAr : gps.roadNameEn}
        t={t}
        onResetTrip={handleResetTrip}
        onDeleteHistoryItem={handleDeleteHistoryItem}
        onClearHistory={handleClearTripHistory}
        onCsvDownloaded={showToast}
        onClose={() => setTripModalOpen(false)}
      />

      {/* Cabin Climate Control Modal */}
      <ClimateControlModal
        open={climateOpen}
        lang={lang}
        climate={climate}
        onChange={setClimate}
        onClose={() => setClimateOpen(false)}
      />

      {/* Spotify & YouTube Music Hub Modal */}
      <MusicPlayerModal
        open={musicHubOpen}
        lang={lang}
        activeSource={musicSource}
        isPlaying={isPlaying}
        onSelectSource={handleSelectMusicSource}
        onPlayPause={() => {
          getNativeBridge()?.dispatchMediaKeyCode?.(85);
          setIsPlaying((p) => !p);
        }}
        onPrevTrack={() => {
          getNativeBridge()?.dispatchMediaKeyCode?.(88);
          setTrackIndex((i) => (i - 1 + activePlaylist.length) % activePlaylist.length);
          setTrackElapsedSec(0);
        }}
        onNextTrack={() => {
          getNativeBridge()?.dispatchMediaKeyCode?.(87);
          setTrackIndex((i) => (i + 1) % activePlaylist.length);
          setTrackElapsedSec(0);
        }}
        onClose={() => setMusicHubOpen(false)}
        onLaunchNativeIntent={(pkg, label) => {
          setMusicHubOpen(false);
          const bridge = (window as unknown as {
            ProtonAndroidBridge?: { launchPackage?: (pkg: string) => boolean };
          }).ProtonAndroidBridge;
          bridge?.launchPackage?.(pkg);
          showToast(
            lang === 'ar'
              ? `تم إرسال أمر تشغيل ${label} (${pkg})`
              : `Dispatched native launch intent for ${label} (${pkg})`
          );
        }}
        onShowToast={showToast}
      />

      {/* Hands-Free Bilingual Voice Command Modal */}
      <VoiceCommandModal
        open={voiceOpen}
        lang={lang}
        onExecuteCommand={handleVoiceCommand}
        onClose={() => setVoiceOpen(false)}
      />

      {/* Notifications Center + Voice Record / Voice-to-Text Reply Modal */}
      <NotificationsModal
        open={notificationsOpen}
        lang={lang}
        notifications={notifications}
        initialSelectedId={selectedNotificationId}
        onSelectNotification={handleMarkNotificationRead}
        onMarkAllRead={handleMarkAllNotificationsRead}
        onSendReply={handleSendNotificationReply}
        onReadAloud={handleReadNotificationAloud}
        onSimulateIncoming={handleSimulateIncomingNotification}
        onClose={() => setNotificationsOpen(false)}
      />

      {/* Step-by-Step First-Time Setup Tutorial (Android Auto & CarbitLink Linking) */}
      <FirstSetupTutorialModal
        open={setupTutorialOpen}
        lang={lang}
        onComplete={() => {
          try {
            window.localStorage.setItem(SETUP_COMPLETED_STORAGE_KEY, '1');
          } catch {
            // ignore
          }
          setSetupTutorialOpen(false);
          showToast(
            lang === 'ar'
              ? 'اكتمل الإعداد الأول — سيارة Proton Saga 2025 جاهزة للانطلاق!'
              : 'First-time setup complete — Proton Saga 2025 Cockpit is ready!'
          );
        }}
        onOpenDiagnostics={() => {
          setSetupTutorialOpen(false);
          setDiagnosticsOpen(true);
        }}
        onClose={() => setSetupTutorialOpen(false)}
      />

      {/* Auto-Detection Connection Diagnostics & Self-Heal Modal */}
      <ConnectionDiagnosticsModal
        open={diagnosticsOpen}
        lang={lang}
        issues={connectionIssues}
        carLinkState={carLinkState}
        obdState={obdState}
        demoMode={demoMode}
        gps={gps}
        online={isOnline}
        permissions={permissions}
        onFixIssue={handleFixConnectionIssue}
        onSimulateFault={handleSimulateConnectionFault}
        onOpenTutorial={() => {
          setDiagnosticsOpen(false);
          setSetupTutorialOpen(true);
        }}
        onClose={() => setDiagnosticsOpen(false)}
      />

      {/* Smart Android Auto & CarbitLink EasyConnection Projection Modal */}
      <AndroidAutoModal
        open={androidAutoOpen}
        lang={lang}
        t={t}
        onClose={() => setAndroidAutoOpen(false)}
        onLaunch={(pkg) => {
          setAndroidAutoOpen(false);
          const bridge = (window as unknown as {
            ProtonAndroidBridge?: {
              launchPackage?: (pkg: string) => boolean;
              launchAndroidAuto?: () => boolean;
              launchCarbitLink?: () => boolean;
            };
          }).ProtonAndroidBridge;
          if (pkg === 'gb.xxy.hr' || pkg === 'com.google.android.projection.gearhead') {
            bridge?.launchAndroidAuto?.();
          } else if (pkg === 'net.easyconn' || pkg === 'com.carbitlink.easyconnection') {
            bridge?.launchCarbitLink?.();
          } else {
            bridge?.launchPackage?.(pkg);
          }
          showToast(`${t.androidAuto.launchedToast} (${pkg})`);
        }}
        onOpenTutorial={() => {
          setAndroidAutoOpen(false);
          setSetupTutorialOpen(true);
        }}
        onOpenDiagnostics={() => {
          setAndroidAutoOpen(false);
          setDiagnosticsOpen(true);
        }}
        onOpenPhoneCompanion={() => {
          setAndroidAutoOpen(false);
          handleSwitchViewMode('companion');
        }}
      />

      {/* Kotlin & Jetpack Compose Material 3 Project Source & APK ZIP Export Modal */}
      <KotlinCodeModal
        open={kotlinModalOpen}
        lang={lang}
        onClose={() => setKotlinModalOpen(false)}
      />

      {/* Clean Non-Disruptive Toast Feedback (Positioned cleanly above Bottom Dock) */}
      {toastMessage && (
        <div
          role="status"
          className="fixed bottom-28 inset-x-4 z-50 flex justify-center pointer-events-none"
        >
          <div className="px-5 py-2.5 rounded-2xl bg-slate-900/95 dark:bg-cyan-500 text-white dark:text-[#041018] text-sm font-extrabold shadow-xl border border-slate-700 dark:border-cyan-300">
            {toastMessage}
          </div>
        </div>
      )}
    </div>
  );
}
