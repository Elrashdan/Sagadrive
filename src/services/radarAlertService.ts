import { haversineDistanceMeters } from './overpassSpeedLimit';

export type RadarType = 'fixed' | 'mobile' | 'redlight' | 'average';

export interface RadarLocation {
  id: string;
  lat: number;
  lng: number;
  speedLimitKmh: number;
  type: RadarType;
  labelAr: string;
  labelEn: string;
}

export interface ActiveRadarAlert {
  radar: RadarLocation;
  distanceMeters: number;
  isApproaching: boolean;
  isOverLimit: boolean;
  severity: 'approaching' | 'imminent' | 'danger';
}

// Known Cairo El-Moshir Tantawy Axis, Ring Road & 90th St speed camera locations
export const KNOWN_RADAR_LOCATIONS: RadarLocation[] = [
  {
    id: 'rad-moshir-1',
    lat: 30.0195,
    lng: 31.3958,
    speedLimitKmh: 80,
    type: 'fixed',
    labelAr: 'رادار ثابت · محور المشير طنطاوي',
    labelEn: 'Fixed Radar · El-Moshir Tantawy',
  },
  {
    id: 'rad-ring-1',
    lat: 30.0289,
    lng: 31.4218,
    speedLimitKmh: 100,
    type: 'fixed',
    labelAr: 'رادار ثابت · الطريق الدائري (التجمع)',
    labelEn: 'Fixed Radar · Cairo Ring Road',
  },
  {
    id: 'rad-90-north',
    lat: 30.0352,
    lng: 31.4382,
    speedLimitKmh: 80,
    type: 'mobile',
    labelAr: 'كمين رادار متحرك · التسعين الشمالي',
    labelEn: 'Mobile Radar · North 90th St',
  },
  {
    id: 'rad-90-south',
    lat: 30.0258,
    lng: 31.4418,
    speedLimitKmh: 60,
    type: 'redlight',
    labelAr: 'رادار إشارة وسرعة · التسعين الجنوبي',
    labelEn: 'Red Light & Speed Cam · South 90th',
  },
  {
    id: 'rad-ring-maadi',
    lat: 30.0176,
    lng: 31.4185,
    speedLimitKmh: 100,
    type: 'average',
    labelAr: 'رادار متوسط السرعة · الدائري المعادي',
    labelEn: 'Average Speed Zone · Maadi Ring Rd',
  },
];

function computeBearingDeg(lat1: number, lng1: number, lat2: number, lng2: number): number {
  const toRad = (d: number) => (d * Math.PI) / 180;
  const dLng = toRad(lng2 - lng1);
  const y = Math.sin(dLng) * Math.cos(toRad(lat2));
  const x =
    Math.cos(toRad(lat1)) * Math.sin(toRad(lat2)) -
    Math.sin(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.cos(dLng);
  return ((Math.atan2(y, x) * 180) / Math.PI + 360) % 360;
}

function angularDifferenceDeg(a: number, b: number): number {
  const diff = Math.abs(a - b) % 360;
  return diff > 180 ? 360 - diff : diff;
}

/**
 * Evaluates whether the vehicle is approaching any known radar location within 800m
 * (Radarbot-style directional cone check).
 */
export function detectApproachingRadar(
  lat: number,
  lng: number,
  headingDeg: number,
  currentSpeedKmh: number,
  radars: RadarLocation[],
  maxRangeMeters = 800
): ActiveRadarAlert | null {
  let closest: ActiveRadarAlert | null = null;

  for (const radar of radars) {
    const dist = haversineDistanceMeters(lat, lng, radar.lat, radar.lng);
    if (dist > maxRangeMeters || dist < 12) continue;

    const bearingToRadar = computeBearingDeg(lat, lng, radar.lat, radar.lng);
    const angleDiff = angularDifferenceDeg(headingDeg, bearingToRadar);
    // Vehicle must be heading generally toward the radar (within ±68°)
    const isApproaching = angleDiff <= 68;
    if (!isApproaching) continue;

    const isOverLimit = currentSpeedKmh > radar.speedLimitKmh;
    const severity: ActiveRadarAlert['severity'] =
      isOverLimit && dist <= 550
        ? 'danger'
        : dist <= 300
        ? 'imminent'
        : 'approaching';

    if (!closest || dist < closest.distanceMeters) {
      closest = {
        radar,
        distanceMeters: Math.round(dist),
        isApproaching: true,
        isOverLimit,
        severity,
      };
    }
  }

  return closest;
}

let lastOsmRadarFetch = 0;

/**
 * Queries OpenStreetMap Overpass API for real speed cameras (`highway=speed_camera`)
 * within 2.5km of live GPS coordinates (throttled to every 60s).
 */
export async function fetchNearbyOsmRadars(
  lat: number,
  lng: number
): Promise<RadarLocation[]> {
  const now = Date.now();
  if (now - lastOsmRadarFetch < 60000) return [];
  lastOsmRadarFetch = now;

  const query = `[out:json][timeout:6];node(around:2500,${lat.toFixed(4)},${lng.toFixed(4)})["highway"="speed_camera"];out;`;

  try {
    const controller = new AbortController();
    const timer = window.setTimeout(() => controller.abort(), 5000);
    const res = await fetch('https://overpass-api.de/api/interpreter', {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: `data=${encodeURIComponent(query)}`,
      signal: controller.signal,
    });
    window.clearTimeout(timer);
    if (!res.ok) return [];
    const data = (await res.json()) as {
      elements?: Array<{ id: number; lat: number; lon: number; tags?: Record<string, string> }>;
    };
    return (data.elements ?? []).map((el) => {
      const parsedLimit = parseInt(el.tags?.maxspeed ?? '80', 10);
      const speedLimitKmh = Number.isNaN(parsedLimit) ? 80 : parsedLimit;
      return {
        id: `osm-${el.id}`,
        lat: el.lat,
        lng: el.lon,
        speedLimitKmh,
        type: 'fixed' as RadarType,
        labelAr: `رادار طريق (OSM) · ${speedLimitKmh} كم/س`,
        labelEn: `Speed Camera (OSM) · ${speedLimitKmh} km/h`,
      };
    });
  } catch {
    return [];
  }
}

let radarAudioCtx: AudioContext | null = null;

/**
 * Plays a crisp Radarbot-inspired proximity alert chime.
 */
export function playRadarProximityBeep(urgent: boolean): void {
  try {
    const AudioContextClass =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
    if (!AudioContextClass) return;
    if (!radarAudioCtx) {
      radarAudioCtx = new AudioContextClass();
    }
    if (radarAudioCtx.state === 'suspended') {
      void radarAudioCtx.resume();
    }

    const now = radarAudioCtx.currentTime;
    const playPulse = (offset: number, freq: number, dur: number) => {
      if (!radarAudioCtx) return;
      const osc = radarAudioCtx.createOscillator();
      const gain = radarAudioCtx.createGain();
      osc.type = urgent ? 'triangle' : 'sine';
      osc.frequency.setValueAtTime(freq, now + offset);
      gain.gain.setValueAtTime(0.001, now + offset);
      gain.gain.exponentialRampToValueAtTime(urgent ? 0.11 : 0.07, now + offset + 0.015);
      gain.gain.exponentialRampToValueAtTime(0.001, now + offset + dur);
      osc.connect(gain);
      gain.connect(radarAudioCtx.destination);
      osc.start(now + offset);
      osc.stop(now + offset + dur);
    };

    if (urgent) {
      playPulse(0, 1320, 0.11);
      playPulse(0.14, 1320, 0.11);
      playPulse(0.28, 1568, 0.14);
    } else {
      playPulse(0, 987.77, 0.12);
      playPulse(0.16, 1318.51, 0.14);
    }
  } catch {
    // Ignore prior to user audio unlock
  }
}
