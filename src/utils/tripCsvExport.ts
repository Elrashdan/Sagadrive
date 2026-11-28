import { AppLanguage, TripHistoryEntry, TripStats } from '../types/automotive';

export interface CsvTripRow {
  tripType: 'Current Session' | 'Saved Trip';
  tripId: string;
  startedAtIso: string;
  endedAtIso: string;
  route: string;
  distanceKm: number;
  fuelConsumptionL100: number | null;
  estimatedFuelLiters: number | null;
  averageSpeedKmh: number;
  topSpeedKmh: number;
  maxRpm: number;
  drivingTimeSec: number;
  drivingTimeFormatted: string;
}

const CSV_HEADERS = [
  'Trip Type',
  'Trip ID',
  'Started At',
  'Ended At',
  'Route',
  'Distance (km)',
  'Fuel Consumption (L/100km)',
  'Estimated Fuel Used (L)',
  'Average Speed (km/h)',
  'Top Speed (km/h)',
  'Max RPM',
  'Driving Time (sec)',
  'Driving Time (H:MM:SS)',
] as const;

export function formatCsvDuration(totalSeconds: number): string {
  const secs = Math.max(0, Math.floor(totalSeconds));
  const hours = Math.floor(secs / 3600);
  const mins = Math.floor((secs % 3600) / 60);
  const remSecs = secs % 60;
  return `${hours}:${String(mins).padStart(2, '0')}:${String(remSecs).padStart(2, '0')}`;
}

function escapeCsvCell(value: string | number | null | undefined): string {
  if (value === null || value === undefined) return '';
  let str = String(value);
  // Mitigate spreadsheet formula injection for untrusted text fields
  if (/^[=+\-@\t\r]/.test(str)) {
    str = `'${str}`;
  }
  if (/[",\r\n]/.test(str)) {
    return `"${str.replace(/"/g, '""')}"`;
  }
  return str;
}

function estimateFuelLiters(distanceKm: number, consumptionL100: number | null): number | null {
  if (consumptionL100 === null || !Number.isFinite(consumptionL100) || consumptionL100 < 0) {
    return null;
  }
  return Number(((distanceKm * consumptionL100) / 100).toFixed(3));
}

export function buildCurrentTripCsvRow(
  stats: TripStats,
  routeName: string
): CsvTripRow {
  const now = Date.now();
  const distanceKm = Number(stats.distanceKm.toFixed(2));
  const fuelL100 =
    stats.avgConsumptionL100 !== null ? Number(stats.avgConsumptionL100.toFixed(1)) : null;

  return {
    tripType: 'Current Session',
    tripId: `current-${stats.startedAt}`,
    startedAtIso: new Date(stats.startedAt).toISOString(),
    endedAtIso: new Date(now).toISOString(),
    route: routeName,
    distanceKm,
    fuelConsumptionL100: fuelL100,
    estimatedFuelLiters: estimateFuelLiters(distanceKm, fuelL100),
    averageSpeedKmh: Number(stats.averageSpeedKmh.toFixed(1)),
    topSpeedKmh: Math.round(stats.maxSpeedKmh),
    maxRpm: Math.round(stats.maxRpm),
    drivingTimeSec: Math.round(stats.movingSeconds),
    drivingTimeFormatted: formatCsvDuration(stats.movingSeconds),
  };
}

export function buildHistoryTripCsvRow(
  entry: TripHistoryEntry,
  lang: AppLanguage
): CsvTripRow {
  const startedAtMs = Math.max(0, entry.endedAt - Math.round(entry.movingSeconds) * 1000);
  const distanceKm = Number(entry.distanceKm.toFixed(2));
  const fuelL100 = Number(entry.avgConsumptionL100.toFixed(1));

  return {
    tripType: 'Saved Trip',
    tripId: entry.id,
    startedAtIso: new Date(startedAtMs).toISOString(),
    endedAtIso: new Date(entry.endedAt).toISOString(),
    route: lang === 'ar' ? entry.routeNameAr : entry.routeNameEn,
    distanceKm,
    fuelConsumptionL100: fuelL100,
    estimatedFuelLiters: estimateFuelLiters(distanceKm, fuelL100),
    averageSpeedKmh: Number(entry.averageSpeedKmh.toFixed(1)),
    topSpeedKmh: Math.round(entry.maxSpeedKmh),
    maxRpm: Math.round(entry.maxRpm),
    drivingTimeSec: Math.round(entry.movingSeconds),
    drivingTimeFormatted: formatCsvDuration(entry.movingSeconds),
  };
}

export function serializeTripsToCsv(rows: CsvTripRow[]): string {
  const headerLine = CSV_HEADERS.map(escapeCsvCell).join(',');
  const dataLines = rows.map((row) =>
    [
      row.tripType,
      row.tripId,
      row.startedAtIso,
      row.endedAtIso,
      row.route,
      row.distanceKm.toFixed(2),
      row.fuelConsumptionL100 !== null ? row.fuelConsumptionL100.toFixed(1) : '',
      row.estimatedFuelLiters !== null ? row.estimatedFuelLiters.toFixed(3) : '',
      row.averageSpeedKmh.toFixed(1),
      row.topSpeedKmh,
      row.maxRpm,
      row.drivingTimeSec,
      row.drivingTimeFormatted,
    ]
      .map(escapeCsvCell)
      .join(',')
  );

  return [headerLine, ...dataLines].join('\r\n');
}

export function triggerCsvDownload(csvContent: string, filename: string): boolean {
  if (typeof window === 'undefined' || typeof document === 'undefined') {
    return false;
  }

  // If running inside the native Android WebView bridge, offer native share sheet
  const nativeBridge = (window as unknown as {
    ProtonAndroidBridge?: {
      isNativeAndroid?: () => boolean;
      shareDiagnosticLogs?: (extraText: string) => void;
    };
  }).ProtonAndroidBridge;

  if (nativeBridge?.isNativeAndroid?.() && nativeBridge.shareDiagnosticLogs) {
    nativeBridge.shareDiagnosticLogs(`--- ${filename} ---\n${csvContent}`);
    return true;
  }

  // Prepend UTF-8 BOM so Excel and Google Sheets preserve Arabic & Unicode text cleanly
  const blob = new Blob(['\uFEFF' + csvContent], {
    type: 'text/csv;charset=utf-8;',
  });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  link.style.display = 'none';
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  return true;
}

export function formatCsvFilename(prefix: string): string {
  const now = new Date();
  const stamp = [
    now.getFullYear(),
    String(now.getMonth() + 1).padStart(2, '0'),
    String(now.getDate()).padStart(2, '0'),
    '-',
    String(now.getHours()).padStart(2, '0'),
    String(now.getMinutes()).padStart(2, '0'),
  ].join('');
  return `${prefix}-${stamp}.csv`;
}
