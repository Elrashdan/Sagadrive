export type NavTab = 'cockpit' | 'youtube' | 'browser' | 'apps' | 'settings';

export type AppLanguage = 'ar' | 'en';

export type ThemeMode = 'dark' | 'light';

export type UiScale = 0.9 | 1 | 1.1;

export type SpeedSource = 'obd2' | 'gps' | 'demo';

export type ObdConnectionState = 'connected' | 'connecting' | 'demo' | 'disconnected';

export type DrivingScenario =
  | 'auto_cycle'
  | 'city_cruise'
  | 'highway_overspeed'
  | 'overheat_test'
  | 'low_battery_test'
  | 'manual';

export interface Obd2Telemetry {
  speedKmh: number;
  rpm: number;
  coolantTempC: number;
  batteryVoltage: number;
  gear: 'P' | 'N' | '1' | '2' | '3' | '4';
  throttlePct: number;
  fuelConsumptionLPer100Km: number | null;
  fuelRateLPerHour: number;
  source: SpeedSource;
  rawPids: {
    pid010D: string;
    pid010C: string;
    pid0105: string;
    pid0111: string;
    atrv: string;
  };
}

export interface GpsPosition {
  lat: number;
  lng: number;
  heading: number;
  gpsSpeedKmh: number;
  accuracyMeters: number;
  locked: boolean;
  roadNameAr: string;
  roadNameEn: string;
}

export interface RoadSpeedLimitState {
  limitKmh: number | null;
  source: 'overpass' | 'demo' | 'cached' | 'unknown';
  roadName?: string;
  lastUpdated: number;
}

export interface ObdDevice {
  id: string;
  name: string;
  mac: string;
  protocol: string;
  rssi: number;
}

export interface IncomingCallState {
  active: boolean;
  status: 'ringing' | 'connected';
  callerName: string;
  callerNumber: string;
  startedAt: number;
  muted: boolean;
}

export type MusicSource = 'spotify' | 'ytmusic' | 'bt_audio';

export interface MediaTrack {
  id: string;
  source: MusicSource;
  titleAr: string;
  titleEn: string;
  artistAr: string;
  artistEn: string;
  durationSec: number;
  accent: string;
}

export interface PermissionItem {
  id: string;
  androidPermission: string;
  titleAr: string;
  titleEn: string;
  reasonAr: string;
  reasonEn: string;
  granted: boolean;
}

export type CallRoutingMode = 'dashboard' | 'android_auto';

export interface TripStats {
  distanceKm: number;
  movingSeconds: number;
  averageSpeedKmh: number;
  avgConsumptionL100: number | null;
  maxRpm: number;
  maxSpeedKmh: number;
  stationarySeconds: number;
  startedAt: number;
}

export interface TripHistoryEntry {
  id: string;
  endedAt: number;
  routeNameAr: string;
  routeNameEn: string;
  distanceKm: number;
  averageSpeedKmh: number;
  maxRpm: number;
  maxSpeedKmh: number;
  movingSeconds: number;
  avgConsumptionL100: number;
}

export type CarNotificationApp = 'whatsapp' | 'messages' | 'telegram' | 'system';

export interface NotificationReply {
  id: string;
  mode: 'voice_text' | 'voice_note';
  text?: string;
  audioUrl?: string;
  durationSec?: number;
  sentAt: number;
}

export interface CarNotification {
  id: string;
  app: CarNotificationApp;
  senderAr: string;
  senderEn: string;
  messageAr: string;
  messageEn: string;
  receivedAt: number;
  unread: boolean;
  replies: NotificationReply[];
}

export type CarLinkState = 'connected_usb' | 'connected_wireless' | 'carbitlink_conflict' | 'cable_charge_only' | 'disconnected';

export type DiagnosticChannel = 'usb_link' | 'obd2' | 'gps' | 'network' | 'permissions';

export interface ConnectionIssue {
  id: string;
  channel: DiagnosticChannel;
  severity: 'warning' | 'critical';
  titleAr: string;
  titleEn: string;
  causeAr: string;
  causeEn: string;
  fixLabelAr: string;
  fixLabelEn: string;
  fixAction: 'fix_usb_link' | 'reconnect_obd' | 'enable_demo_obd' | 'retry_gps' | 'grant_permissions' | 'open_tutorial';
}



