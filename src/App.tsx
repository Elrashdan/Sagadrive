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
import { IncomingCallBanner } from './components/IncomingCallBanner';
import { RadarAlertBanner } from './components/RadarAlertBanner';
import { NotificationBanner } from './components/NotificationBanner';
import { LiveMapPanel } from './components/cockpit/LiveMapPanel';
import { SagaStatusPanel } from './components/cockpit/SagaStatusPanel';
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
    if (!raw) return SEED_TRIP_HISTORY;
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : SEED_TRIP_HISTORY;
  } catch {
    return SEED_TRIP_HISTORY;
  }
}

function createEmptyTrip(): TripStats {
  return {
    distanceKm: 0,
    movingSeconds: 0,
    averageSpeedKmh: 0,
    maxRpm: 0,
    maxSpeedKmh: 0,
    stationarySeconds: 0,
    startedAt: Date.now(),
  };
}

export default function App() {
  // Core Head Unit State (Defaults: Arabic RTL, OLED Dark, Demo Mode ON)
  const [activeTab, setActiveTab] = useState<NavTab>('cockpit');
  const [lang, setLang] = useState<AppLanguage>('ar');
  const [theme, setTheme] = useState<ThemeMode>('dark');
  const [uiScale, setUiScale] = useState<UiScale>(1);

  // OBD2 & Demo Mode State
  const [demoMode, setDemoMode] = useState<boolean>(true);
  const [scenario, setScenario] = useState<DrivingScenario>('auto_cycle');
  const [manualSpeedKmh, setManualSpeedKmh] = useState<number>(85);
  const [manualLimitKmh, setManualLimitKmh] = useState<number>(80);
  const [overspeedBeep, setOverspeedBeep] = useState<boolean>(true);
  const [radarAlertsEnabled, setRadarAlertsEnabled] = useState<boolean>(true);
  const [obdState, setObdState] = useState<ObdConnectionState>('demo');
  const [selectedObdDeviceId, setSelectedObdDeviceId] = useState<string | null>(null);
  const [autoReconnect, setAutoReconnect] = useState<boolean>(true);

  const [telemetry, setTelemetry] = useState<Obd2Telemetry>(() =>
    sampleMockObd2Telemetry(6, 'auto_cycle', 85)
  );

  // GPS, Road Speed Limit & Radarbot Speed Camera State
  const [gps, setGps] = useState<GpsPosition>(() => {
    const start = sampleDemoGpsPosition(0);
    return {
      lat: start.lat,
      lng: start.lng,
      heading: start.heading,
      gpsSpeedKmh: 0,
      accuracyMeters: 5,
      locked: true,
      roadNameAr: start.roadNameAr,
      roadNameEn: start.roadNameEn,
    };
  });

  const [speedLimit, setSpeedLimit] = useState<RoadSpeedLimitState>({
    limitKmh: 80,
    source: 'demo',
    lastUpdated: Date.now(),
  });

  const [radars, setRadars] = useState<RadarLocation[]>(KNOWN_RADAR_LOCATIONS);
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
  const [isPlaying, setIsPlaying] = useState(true);
  const [trackElapsedSec, setTrackElapsedSec] = useState(48);
  const [volume, setVolume] = useState(70);
  const [musicHubOpen, setMusicHubOpen] = useState(false);

  // Call Routing, Voice, Notifications, Setup Tutorial, Connection Auto-Detection, Modals, Permissions, Browser URL, Toast
  const [callRoute, setCallRoute] = useState<CallRoutingMode>('dashboard');
  const [incomingCall, setIncomingCall] = useState<IncomingCallState | null>(null);
  const [voiceOpen, setVoiceOpen] = useState(false);
  const [mapFullscreen, setMapFullscreen] = useState(false);
  const [androidAutoOpen, setAndroidAutoOpen] = useState(false);
  const [kotlinModalOpen, setKotlinModalOpen] = useState(false);
  const [notifications, setNotifications] = useState<CarNotification[]>(INITIAL_NOTIFICATIONS);
  const [notificationsOpen, setNotificationsOpen] = useState(false);
  const [selectedNotificationId, setSelectedNotificationId] = useState<string | null>(null);
  const [bannerNotification, setBannerNotification] = useState<CarNotification | null>(null);
  const [setupTutorialOpen, setSetupTutorialOpen] = useState(false);
  const [diagnosticsOpen, setDiagnosticsOpen] = useState(false);
  const [carLinkState, setCarLinkState] = useState<CarLinkState>('connected_usb');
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

  // Real Geolocation + Overpass Road Speed Limit + OSM Speed Cameras when Demo Mode is OFF
  useEffect(() => {
    if (demoMode) return;
    if (!('geolocation' in navigator)) {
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

        const [limitRes, osmRadars] = await Promise.all([
          fetchRoadSpeedLimit(lat, lng),
          fetchNearbyOsmRadars(lat, lng),
        ]);

        setSpeedLimit(limitRes);

        if (osmRadars.length > 0) {
          setRadars((prev) => {
            const existingIds = new Set(prev.map((r) => r.id));
            const uniqueNew = osmRadars.filter((r) => !existingIds.has(r.id));
            return uniqueNew.length > 0 ? [...prev, ...uniqueNew] : prev;
          });
        }

        setGps((prev) => ({
          lat,
          lng,
          heading: Number.isNaN(heading) ? prev.heading : heading,
          gpsSpeedKmh,
          accuracyMeters: Math.round(position.coords.accuracy || 10),
          locked: true,
          roadNameAr: limitRes.roadName || prev.roadNameAr,
          roadNameEn: limitRes.roadName || prev.roadNameEn,
        }));

        if (obdState !== 'connected') {
          const drivetrain = computeSagaDrivetrain(gpsSpeedKmh, 'city_cruise');
          const fuel = calculateFuelEfficiency(gpsSpeedKmh, drivetrain.throttlePct);
          setTelemetry({
            speedKmh: gpsSpeedKmh,
            rpm: gpsSpeedKmh > 0 ? drivetrain.rpm : 820,
            coolantTempC: 89,
            batteryVoltage: 14.1,
            gear: drivetrain.gear,
            throttlePct: drivetrain.throttlePct,
            fuelConsumptionLPer100Km: fuel.fuelConsumptionLPer100Km,
            fuelRateLPerHour: fuel.fuelRateLPerHour,
            source: 'gps',
            rawPids: formatElm327RawPids(
              gpsSpeedKmh,
              drivetrain.rpm,
              89,
              14.1,
              drivetrain.throttlePct
            ),
          });
        }
      },
      () => {
        setGps((prev) => ({ ...prev, locked: false }));
      },
      { enableHighAccuracy: true, maximumAge: 3000, timeout: 10000 }
    );

    return () => navigator.geolocation.clearWatch(watchId);
  }, [demoMode, obdState]);

  // Connected OBD2 (ELM327 live stream when paired outside Demo Mode)
  useEffect(() => {
    if (demoMode || obdState !== 'connected') return;

    const interval = window.setInterval(() => {
      elapsedRef.current += 0.25;
      const baseSpeed = Math.max(
        gps.gpsSpeedKmh,
        Math.round(42 + Math.sin(elapsedRef.current * 0.4) * 28)
      );
      const drivetrain = computeSagaDrivetrain(baseSpeed, 'city_cruise');
      const fuel = calculateFuelEfficiency(baseSpeed, drivetrain.throttlePct);
      const coolant = Math.round(90 + Math.sin(elapsedRef.current * 0.2) * 1.8);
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
    }, 250);

    return () => window.clearInterval(interval);
  }, [demoMode, obdState, gps.gpsSpeedKmh]);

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

    setTripStats((prev) => {
      const nextMaxRpm = Math.max(prev.maxRpm, telemetry.rpm);
      const nextMaxSpeed = Math.max(prev.maxSpeedKmh, telemetry.speedKmh);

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

  // Media Player State & Progress Ticker
  const activePlaylist = MEDIA_PLAYLISTS[musicSource];
  const currentTrack = activePlaylist[trackIndex % activePlaylist.length];

  useEffect(() => {
    if (!isPlaying) return;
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
  }, [isPlaying, currentTrack.durationSec, activePlaylist.length]);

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

  const handleToggleDemoMode = (enabled: boolean) => {
    setDemoMode(enabled);
    if (enabled) {
      setObdState('demo');
      showToast(
        lang === 'ar'
          ? 'تم تفعيل وضع المحاكاة (OBD2 Mock Service)'
          : 'Demo Mode (OBD2 Mock Service) enabled'
      );
    } else {
      setObdState(selectedObdDeviceId ? 'connected' : 'disconnected');
      showToast(
        lang === 'ar'
          ? 'تم إيقاف المحاكاة — التحويل إلى GPS / OBD2 المباشر'
          : 'Demo Mode paused — switching to live GPS / OBD2'
      );
    }
  };

  const handleConnectObdDevice = (device: ObdDevice) => {
    setDemoMode(false);
    setSelectedObdDeviceId(device.id);
    setObdState('connecting');
    showToast(
      lang === 'ar'
        ? `جاري تهيئة ${device.name} (ATZ · ATE0 · ATSP0)...`
        : `Initializing ${device.name} (ATZ · ATE0 · ATSP0)...`
    );
    window.setTimeout(() => {
      setObdState('connected');
      showToast(
        lang === 'ar'
          ? `تم الاتصال بمحول ${device.name} بنجاح`
          : `Connected to ${device.name} via SPP`
      );
    }, 900);
  };

  const handleDisconnectObd = () => {
    setSelectedObdDeviceId(null);
    setObdState('disconnected');
    showToast(
      lang === 'ar'
        ? 'تم قطع اتصال OBD2 — تم التبديل لسرعة GPS تلقائياً'
        : 'OBD2 disconnected — fell back to GPS speed'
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

  const trackProgressPct = Math.min(
    100,
    Math.round((trackElapsedSec / currentTrack.durationSec) * 100)
  );

  return (
    <div
      className="h-screen w-screen overflow-hidden flex flex-row liquid-backdrop text-slate-900 dark:text-slate-50 transition-colors duration-200"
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

      {/* Sleek Apple CarPlay Vertical Dock Rail (auto-mirrors to Right in RTL Arabic, Left in LTR English) */}
      <CarPlayDock
        activeTab={activeTab}
        onSelectTab={(tab) => {
          setActiveTab(tab);
          setMapFullscreen(false);
        }}
        lang={lang}
        t={t}
        theme={theme}
        onToggleTheme={() => setTheme((prev) => (prev === 'dark' ? 'light' : 'dark'))}
        gpsLocked={gps.locked}
        obdState={obdState}
        musicSource={musicSource}
        cabinTempC={climate.tempC}
        hasActiveCall={Boolean(incomingCall?.active)}
        unreadNotificationsCount={unreadNotificationsCount}
        connectionIssueCount={connectionIssues.length}
        onOpenMusicHub={() => setMusicHubOpen(true)}
        onOpenClimate={() => setClimateOpen(true)}
        onOpenTripHistory={() => {
          setTripModalInitialTab('history');
          setTripModalAutoTriggered(false);
          setTripModalOpen(true);
        }}
        onOpenAndroidAuto={() => setAndroidAutoOpen(true)}
        onOpenVoice={() => setVoiceOpen(true)}
        onOpenNotifications={() => setNotificationsOpen(true)}
        onOpenDiagnostics={() => setDiagnosticsOpen(true)}
      />

      {/* Full-Height CarPlay Stage */}
      <main className="flex-1 min-w-0 h-full p-3.5 overflow-hidden">
        {activeTab === 'cockpit' && (
          <div className="h-full w-full flex flex-col md:flex-row gap-3.5 overflow-hidden">
            {/* Start Panel (38% split, or 100% in Google Maps Full-Screen Mode) */}
            <div
              className={
                mapFullscreen
                  ? 'w-full h-full min-h-0 flex-1'
                  : 'md:w-[38%] h-[36%] md:h-full min-h-0 shrink-0'
              }
            >
              <LiveMapPanel
                gps={gps}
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
                onReportRadar={handleReportRadarHere}
                onNavigateDestination={handleNavigateDestination}
              />
            </div>

            {!mapFullscreen && (
              <>
                {/* Center Panel (31%): Proton Branding, Speed Limit, Saga Silhouette, Current Consumption & Quick App Icons */}
                <div className="md:w-[31%] h-[32%] md:h-full min-h-0 shrink-0">
                  <SagaStatusPanel
                    telemetry={telemetry}
                    speedLimit={speedLimit}
                    obdState={obdState}
                    isOverSpeed={isOverSpeed}
                    lang={lang}
                    t={t}
                    onOpenAndroidAuto={() => setAndroidAutoOpen(true)}
                    onOpenPlayStore={() => {
                      const bridge = (window as unknown as {
                        ProtonAndroidBridge?: { launchPackage?: (pkg: string) => boolean };
                      }).ProtonAndroidBridge;
                      bridge?.launchPackage?.('com.android.vending');
                      showToast(
                        lang === 'ar'
                          ? 'تم التبديل إلى متجر Google Play (com.android.vending)'
                          : 'Switching to Google Play Store (com.android.vending)'
                      );
                    }}
                    onSelectTab={setActiveTab}
                    onOpenMusicApp={handleOpenMusicApp}
                  />
                </div>

                {/* End Panel (31%): Minimalist Speedometer/RPM Arc + CarPlay Now Playing Tile */}
                <div className="md:w-[31%] h-[32%] md:h-full min-h-0 flex-1">
                  <SpeedometerMediaPanel
                    telemetry={telemetry}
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
                    onPlayPause={() => setIsPlaying((p) => !p)}
                    onPrevTrack={() => {
                      setTrackIndex((i) => (i - 1 + activePlaylist.length) % activePlaylist.length);
                      setTrackElapsedSec(0);
                    }}
                    onNextTrack={() => {
                      setTrackIndex((i) => (i + 1) % activePlaylist.length);
                      setTrackElapsedSec(0);
                    }}
                    onVolumeChange={(delta) =>
                      setVolume((v) => Math.max(0, Math.min(100, v + delta)))
                    }
                  />
                </div>
              </>
            )}
          </div>
        )}

        {activeTab === 'youtube' && <YouTubeScreen lang={lang} t={t} />}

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
            onToggleAutoReconnect={() => setAutoReconnect((r) => !r)}
            onRequestPermission={handleRequestPermission}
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

      {/* Auto-Detected Connection Problem Floating Chip (Only appears when a real issue is detected) */}
      {connectionIssues.length > 0 && !diagnosticsOpen && (
        <button
          type="button"
          onClick={() => setDiagnosticsOpen(true)}
          className="fixed bottom-4 end-4 z-40 min-h-[44px] px-4 rounded-2xl bg-amber-500 text-slate-950 font-extrabold text-xs shadow-2xl border border-amber-300 flex items-center gap-2 cursor-pointer active:scale-95"
        >
          <span>
            {lang === 'ar'
              ? `تم اكتشاف ${connectionIssues.length} مشكلة اتصال · اضغط للإصلاح`
              : `${connectionIssues.length} Connection Issue(s) Detected · Tap to Fix`}
          </span>
        </button>
      )}

      {/* Trip Summary & Trip History Modal (Auto-triggered after 5 mins at 0 km/h or opened from dock) */}
      <TripSummaryModal
        open={tripModalOpen}
        autoTriggered={tripModalAutoTriggered}
        initialTab={tripModalInitialTab}
        lang={lang}
        stats={tripStats}
        history={tripHistory}
        t={t}
        onResetTrip={handleResetTrip}
        onDeleteHistoryItem={handleDeleteHistoryItem}
        onClearHistory={handleClearTripHistory}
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
        onSelectSource={handleSelectMusicSource}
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
      />

      {/* Kotlin & Jetpack Compose Material 3 Project Source & APK ZIP Export Modal */}
      <KotlinCodeModal
        open={kotlinModalOpen}
        lang={lang}
        onClose={() => setKotlinModalOpen(false)}
      />

      {/* Clean Non-Disruptive Toast Feedback */}
      {toastMessage && (
        <div
          role="status"
          className="fixed bottom-16 inset-x-4 z-50 flex justify-center pointer-events-none"
        >
          <div className="px-5 py-2.5 rounded-2xl bg-slate-900/95 dark:bg-cyan-500 text-white dark:text-[#041018] text-sm font-extrabold shadow-xl border border-slate-700 dark:border-cyan-300">
            {toastMessage}
          </div>
        </div>
      )}
    </div>
  );
}
