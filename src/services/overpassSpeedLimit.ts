import { RoadSpeedLimitState } from '../types/automotive';

interface OverpassCache {
  lat: number;
  lng: number;
  timestamp: number;
  limitKmh: number | null;
  roadName?: string;
}

const MIN_DISTANCE_METERS = 150;
const MIN_INTERVAL_MS = 15000;
const CACHE_TTL_MS = 90000;

let lastQueryCache: OverpassCache | null = null;

export function haversineDistanceMeters(
  lat1: number,
  lon1: number,
  lat2: number,
  lon2: number
): number {
  const R = 6371000;
  const toRad = (deg: number) => (deg * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLon = toRad(lon2 - lon1);
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  return R * c;
}

export function parseMaxSpeed(raw?: string): number | null {
  if (!raw) return null;
  const trimmed = raw.trim().toLowerCase();
  const match = trimmed.match(/(\d{2,3})/);
  if (!match) return null;
  const value = parseInt(match[1], 10);
  if (Number.isNaN(value) || value < 20 || value > 160) return null;
  if (trimmed.includes('mph')) {
    return Math.round(value * 1.60934);
  }
  return value;
}

/**
 * Queries the free OpenStreetMap Overpass API with strict 150m / 15s throttling
 * and graceful fallback to cached or unknown ('--').
 */
export async function fetchRoadSpeedLimit(
  lat: number,
  lng: number,
  force = false
): Promise<RoadSpeedLimitState> {
  const now = Date.now();

  if (!force && lastQueryCache) {
    const elapsed = now - lastQueryCache.timestamp;
    const moved = haversineDistanceMeters(lastQueryCache.lat, lastQueryCache.lng, lat, lng);

    if (elapsed < MIN_INTERVAL_MS && moved < MIN_DISTANCE_METERS) {
      return {
        limitKmh: lastQueryCache.limitKmh,
        source: lastQueryCache.limitKmh ? 'cached' : 'unknown',
        roadName: lastQueryCache.roadName,
        lastUpdated: lastQueryCache.timestamp,
      };
    }
  }

  const query = `[out:json][timeout:6];way(around:35,${lat.toFixed(5)},${lng.toFixed(5)})["maxspeed"];out tags;`;

  try {
    const controller = new AbortController();
    const timeoutId = window.setTimeout(() => controller.abort(), 5500);

    const response = await fetch('https://overpass-api.de/api/interpreter', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/x-www-form-urlencoded',
      },
      body: `data=${encodeURIComponent(query)}`,
      signal: controller.signal,
    });

    window.clearTimeout(timeoutId);

    if (!response.ok) {
      throw new Error(`Overpass HTTP ${response.status}`);
    }

    const json = (await response.json()) as {
      elements?: Array<{ tags?: Record<string, string> }>;
    };

    const elements = json.elements ?? [];
    let detectedLimit: number | null = null;
    let detectedRoad: string | undefined;

    for (const el of elements) {
      const parsed = parseMaxSpeed(el.tags?.maxspeed);
      if (parsed !== null) {
        detectedLimit = parsed;
        detectedRoad = el.tags?.['name:ar'] || el.tags?.name || el.tags?.['name:en'];
        break;
      }
    }

    lastQueryCache = {
      lat,
      lng,
      timestamp: now,
      limitKmh: detectedLimit,
      roadName: detectedRoad,
    };

    return {
      limitKmh: detectedLimit,
      source: detectedLimit ? 'overpass' : 'unknown',
      roadName: detectedRoad,
      lastUpdated: now,
    };
  } catch {
    if (lastQueryCache && now - lastQueryCache.timestamp < CACHE_TTL_MS) {
      return {
        limitKmh: lastQueryCache.limitKmh,
        source: lastQueryCache.limitKmh ? 'cached' : 'unknown',
        roadName: lastQueryCache.roadName,
        lastUpdated: lastQueryCache.timestamp,
      };
    }
    return {
      limitKmh: null,
      source: 'unknown',
      lastUpdated: now,
    };
  }
}
