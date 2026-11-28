import { DrivingScenario, Obd2Telemetry, ObdDevice } from '../types/automotive';

export interface RouteWaypoint {
  lat: number;
  lng: number;
  roadNameAr: string;
  roadNameEn: string;
  speedLimit: number;
}

// Authentic Cairo El-Moshir Tantawy Axis -> Ring Road -> New Cairo route
export const DEMO_ROUTE_WAYPOINTS: RouteWaypoint[] = [
  { lat: 30.0138, lng: 31.3806, roadNameAr: 'محور المشير طنطاوي', roadNameEn: 'El-Moshir Tantawy Axis', speedLimit: 80 },
  { lat: 30.0179, lng: 31.3915, roadNameAr: 'محور المشير طنطاوي', roadNameEn: 'El-Moshir Tantawy Axis', speedLimit: 80 },
  { lat: 30.0226, lng: 31.4038, roadNameAr: 'محور المشير طنطاوي', roadNameEn: 'El-Moshir Tantawy Axis', speedLimit: 80 },
  { lat: 30.0268, lng: 31.4162, roadNameAr: 'الطريق الدائري · التجمع', roadNameEn: 'Cairo Ring Road · New Cairo', speedLimit: 100 },
  { lat: 30.0315, lng: 31.4285, roadNameAr: 'الطريق الدائري · التجمع', roadNameEn: 'Cairo Ring Road · New Cairo', speedLimit: 100 },
  { lat: 30.0361, lng: 31.4410, roadNameAr: 'محور التسعين الشمالي', roadNameEn: 'North 90th Street', speedLimit: 80 },
  { lat: 30.0294, lng: 31.4492, roadNameAr: 'محور التسعين الجنوبي', roadNameEn: 'South 90th Street', speedLimit: 60 },
  { lat: 30.0218, lng: 31.4340, roadNameAr: 'محور التسعين الجنوبي', roadNameEn: 'South 90th Street', speedLimit: 80 },
  { lat: 30.0165, lng: 31.4148, roadNameAr: 'الطريق الدائري · المعادي', roadNameEn: 'Cairo Ring Road · Maadi', speedLimit: 100 },
  { lat: 30.0138, lng: 31.3965, roadNameAr: 'محور المشير طنطاوي', roadNameEn: 'El-Moshir Tantawy Axis', speedLimit: 80 },
];

export const PAIRED_ELM327_DEVICES: ObdDevice[] = [
  { id: 'elm-01', name: 'OBDII ELM327 v1.5', mac: '00:1D:A5:68:98:8B', protocol: 'ISO 15765-4 CAN (11 bit, 500k)', rssi: -52 },
  { id: 'elm-02', name: 'Vgate iCar Pro BT4.0', mac: '66:1E:22:09:4F:A1', protocol: 'ISO 15765-4 CAN (11 bit, 500k)', rssi: -61 },
  { id: 'elm-03', name: 'KONNWEI KW902 OBD2', mac: 'AA:BB:CC:11:22:33', protocol: 'AUTO (ATSP0)', rssi: -68 },
];

/**
 * Formats realistic ELM327 hex response strings matching real Proton Saga 1.3L ECU responses.
 */
export function formatElm327RawPids(
  speedKmh: number,
  rpm: number,
  coolantTempC: number,
  batteryVoltage: number,
  throttlePct = 18
): Obd2Telemetry['rawPids'] {
  const speedHex = Math.max(0, Math.min(255, Math.round(speedKmh)))
    .toString(16)
    .toUpperCase()
    .padStart(2, '0');

  const rpmScaled = Math.max(0, Math.min(65535, Math.round(rpm * 4)));
  const rpmA = ((rpmScaled >> 8) & 0xff).toString(16).toUpperCase().padStart(2, '0');
  const rpmB = (rpmScaled & 0xff).toString(16).toUpperCase().padStart(2, '0');

  const tempByte = Math.max(0, Math.min(255, Math.round(coolantTempC + 40)))
    .toString(16)
    .toUpperCase()
    .padStart(2, '0');

  const throttleByte = Math.max(0, Math.min(255, Math.round((throttlePct * 255) / 100)))
    .toString(16)
    .toUpperCase()
    .padStart(2, '0');

  return {
    pid010D: `41 0D ${speedHex}`,
    pid010C: `41 0C ${rpmA} ${rpmB}`,
    pid0105: `41 05 ${tempByte}`,
    pid0111: `41 11 ${throttleByte}`,
    atrv: `${batteryVoltage.toFixed(1)}V`,
  };
}

/**
 * Calculates instantaneous fuel efficiency from OBD2 Throttle Position (PID 0111)
 * and Vehicle Speed (PID 010D) calibrated for a 1.3L VVT Proton Saga 2025 engine.
 */
export function calculateFuelEfficiency(
  speedKmh: number,
  throttlePct: number
): { fuelConsumptionLPer100Km: number | null; fuelRateLPerHour: number } {
  const clampedThrottle = Math.max(0, Math.min(100, throttlePct));
  const clampedSpeed = Math.max(0, speedKmh);

  // Base idle burn (~0.75 L/h) + throttle-dependent load + aerodynamic drag factor
  const fuelRateLPerHour = Number(
    (
      0.75 +
      (clampedThrottle / 100) * 11.4 +
      (clampedSpeed / 140) * (clampedThrottle / 100) * 3.8
    ).toFixed(1)
  );

  if (clampedSpeed < 3) {
    return {
      fuelConsumptionLPer100Km: null,
      fuelRateLPerHour,
    };
  }

  const rawLPer100Km = (fuelRateLPerHour / clampedSpeed) * 100;
  const clampedLPer100Km = Number(Math.max(3.2, Math.min(22.0, rawLPer100Km)).toFixed(1));

  return {
    fuelConsumptionLPer100Km: clampedLPer100Km,
    fuelRateLPerHour,
  };
}

/**
 * Computes realistic 4-speed automatic gear and RPM for the Proton Saga 2025 1.3L VVT.
 */
export function computeSagaDrivetrain(
  speedKmh: number,
  scenario: DrivingScenario
): { rpm: number; gear: Obd2Telemetry['gear']; throttlePct: number } {
  if (speedKmh <= 1) {
    return { rpm: 820, gear: 'N', throttlePct: 6 };
  }
  let gear: Obd2Telemetry['gear'] = '1';
  let ratio = 58;
  if (speedKmh < 26) {
    gear = '1';
    ratio = 78;
  } else if (speedKmh < 54) {
    gear = '2';
    ratio = 50;
  } else if (speedKmh < 86) {
    gear = '3';
    ratio = 37;
  } else {
    gear = '4';
    ratio = 31;
  }

  const baseRpm = 800 + speedKmh * ratio;
  const sportBoost = scenario === 'highway_overspeed' && speedKmh > 95 ? 1150 : 0;
  const rpm = Math.min(6600, Math.max(800, Math.round(baseRpm + sportBoost)));
  const throttlePct = Math.min(92, Math.max(12, Math.round((speedKmh / 120) * 65 + (sportBoost > 0 ? 22 : 0))));

  return { rpm, gear, throttlePct };
}

/**
 * Generates one tick of smooth mock OBD2 telemetry (mirrors Kotlin Obd2MockService coroutine).
 */
export function sampleMockObd2Telemetry(
  elapsedSec: number,
  scenario: DrivingScenario,
  manualSpeedKmh: number
): Obd2Telemetry {
  let speedKmh = 0;
  let coolantTempC = 90;
  let batteryVoltage = 14.2;

  switch (scenario) {
    case 'auto_cycle': {
      // Smooth 48-second driving cycle: 0 -> city 65 -> highway 112 (triggers 80/100 overspeed) -> cruise 78 -> slow 18
      const phase = (elapsedSec % 48) / 48;
      if (phase < 0.18) {
        const p = phase / 0.18;
        speedKmh = 12 + 62 * Math.sin((p * Math.PI) / 2);
      } else if (phase < 0.45) {
        const p = (phase - 0.18) / 0.27;
        speedKmh = 74 + 39 * Math.sin((p * Math.PI) / 2);
      } else if (phase < 0.65) {
        const p = (phase - 0.45) / 0.20;
        speedKmh = 113 - 25 * p + Math.sin(elapsedSec * 1.4) * 2.5;
      } else if (phase < 0.86) {
        const p = (phase - 0.65) / 0.21;
        speedKmh = 88 - 54 * p;
      } else {
        const p = (phase - 0.86) / 0.14;
        speedKmh = Math.max(0, 34 * (1 - p));
      }
      coolantTempC = 89 + Math.sin(elapsedSec * 0.15) * 2.2 + (speedKmh > 100 ? 2.5 : 0);
      batteryVoltage = 14.15 + Math.sin(elapsedSec * 0.4) * 0.12;
      break;
    }
    case 'city_cruise': {
      speedKmh = 62 + Math.sin(elapsedSec * 0.35) * 14 + Math.cos(elapsedSec * 0.18) * 6;
      coolantTempC = 89 + Math.sin(elapsedSec * 0.2) * 1.5;
      batteryVoltage = 14.1 + Math.sin(elapsedSec * 0.3) * 0.1;
      break;
    }
    case 'highway_overspeed': {
      speedKmh = 108 + Math.sin(elapsedSec * 0.5) * 8;
      coolantTempC = 93 + Math.sin(elapsedSec * 0.25) * 1.8;
      batteryVoltage = 14.3 + Math.sin(elapsedSec * 0.4) * 0.08;
      break;
    }
    case 'overheat_test': {
      speedKmh = 74 + Math.sin(elapsedSec * 0.3) * 8;
      coolantTempC = 104 + Math.sin(elapsedSec * 0.5) * 2.4;
      batteryVoltage = 13.7 + Math.sin(elapsedSec * 0.3) * 0.15;
      break;
    }
    case 'low_battery_test': {
      speedKmh = 58 + Math.sin(elapsedSec * 0.35) * 10;
      coolantTempC = 90 + Math.sin(elapsedSec * 0.2) * 1.2;
      batteryVoltage = 11.6 + Math.sin(elapsedSec * 0.45) * 0.22;
      break;
    }
    case 'manual': {
      speedKmh = manualSpeedKmh;
      coolantTempC = speedKmh > 100 ? 93 : 89;
      batteryVoltage = speedKmh > 0 ? 14.2 : 12.6;
      break;
    }
  }

  speedKmh = Math.max(0, Math.min(180, Math.round(speedKmh)));
  coolantTempC = Math.round(coolantTempC);
  batteryVoltage = Number(batteryVoltage.toFixed(1));

  const { rpm, gear, throttlePct } = computeSagaDrivetrain(speedKmh, scenario);
  const { fuelConsumptionLPer100Km, fuelRateLPerHour } = calculateFuelEfficiency(
    speedKmh,
    throttlePct
  );

  return {
    speedKmh,
    rpm,
    coolantTempC,
    batteryVoltage,
    gear,
    throttlePct,
    fuelConsumptionLPer100Km,
    fuelRateLPerHour,
    source: 'demo',
    rawPids: formatElm327RawPids(speedKmh, rpm, coolantTempC, batteryVoltage, throttlePct),
  };
}

/**
 * Computes interpolated GPS coordinate and bearing along the simulated Cairo route.
 */
export function sampleDemoGpsPosition(progress: number): {
  lat: number;
  lng: number;
  heading: number;
  roadNameAr: string;
  roadNameEn: string;
  speedLimit: number;
} {
  const pts = DEMO_ROUTE_WAYPOINTS;
  const totalSegments = pts.length;
  const wrapped = ((progress % totalSegments) + totalSegments) % totalSegments;
  const idx = Math.floor(wrapped);
  const nextIdx = (idx + 1) % totalSegments;
  const frac = wrapped - idx;

  const p1 = pts[idx];
  const p2 = pts[nextIdx];

  const lat = p1.lat + (p2.lat - p1.lat) * frac;
  const lng = p1.lng + (p2.lng - p1.lng) * frac;

  const dLng = ((p2.lng - p1.lng) * Math.PI) / 180;
  const lat1Rad = (p1.lat * Math.PI) / 180;
  const lat2Rad = (p2.lat * Math.PI) / 180;
  const y = Math.sin(dLng) * Math.cos(lat2Rad);
  const x =
    Math.cos(lat1Rad) * Math.sin(lat2Rad) -
    Math.sin(lat1Rad) * Math.cos(lat2Rad) * Math.cos(dLng);
  const heading = ((Math.atan2(y, x) * 180) / Math.PI + 360) % 360;

  return {
    lat,
    lng,
    heading,
    roadNameAr: p1.roadNameAr,
    roadNameEn: p1.roadNameEn,
    speedLimit: p1.speedLimit,
  };
}

let audioCtx: AudioContext | null = null;

/**
 * Plays a crisp, unobtrusive automotive dual-tone warning chime using Web Audio API.
 */
export function playOverSpeedChime(): void {
  try {
    const AudioContextClass =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
    if (!AudioContextClass) return;
    if (!audioCtx) {
      audioCtx = new AudioContextClass();
    }
    if (audioCtx.state === 'suspended') {
      void audioCtx.resume();
    }

    const now = audioCtx.currentTime;
    const playTone = (startTime: number, freq: number, duration: number) => {
      if (!audioCtx) return;
      const osc = audioCtx.createOscillator();
      const gain = audioCtx.createGain();
      osc.type = 'sine';
      osc.frequency.setValueAtTime(freq, startTime);

      gain.gain.setValueAtTime(0.001, startTime);
      gain.gain.exponentialRampToValueAtTime(0.09, startTime + 0.02);
      gain.gain.exponentialRampToValueAtTime(0.001, startTime + duration);

      osc.connect(gain);
      gain.connect(audioCtx.destination);
      osc.start(startTime);
      osc.stop(startTime + duration);
    };

    playTone(now, 880, 0.14);
    playTone(now + 0.17, 1174.66, 0.18);
  } catch {
    // Ignore audio context restrictions prior to user gesture
  }
}
