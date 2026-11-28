import React, { useEffect, useRef, useState } from 'react';
import {
  AlertTriangle,
  BatteryCharging,
  BatteryWarning,
  Fuel,
  Music,
  Pause,
  Play,
  SkipBack,
  SkipForward,
  Thermometer,
  Volume1,
  Volume2,
} from 'lucide-react';
import {
  AppLanguage,
  MediaTrack,
  MusicSource,
  Obd2Telemetry,
  ObdConnectionState,
  RoadSpeedLimitState,
} from '../../types/automotive';
import { Dictionary } from '../../i18n/translations';
import { ProtonLogo, ProtonWordmark } from '../ProtonLogo';
import { SpotifyIcon, YouTubeMusicIcon } from '../AppBrandIcons';

interface SpeedometerMediaPanelProps {
  telemetry: Obd2Telemetry;
  speedLimit: RoadSpeedLimitState;
  obdState: ObdConnectionState;
  isOverSpeed: boolean;
  lang: AppLanguage;
  t: Dictionary;
  musicSource: MusicSource;
  currentTrack: MediaTrack;
  isPlaying: boolean;
  trackProgressPct: number;
  volume: number;
  onSelectMusicSource: (source: MusicSource) => void;
  onOpenMusicHub: () => void;
  onPlayPause: () => void;
  onPrevTrack: () => void;
  onNextTrack: () => void;
  onVolumeChange: (delta: number) => void;
}

const MAX_RPM = 7000;
const REDLINE_RPM = 5500;
const ARC_START_DEG = 135;
const ARC_SWEEP_DEG = 270;

function polarToCartesian(cx: number, cy: number, r: number, angleDeg: number) {
  const rad = ((angleDeg - 90) * Math.PI) / 180;
  return {
    x: cx + r * Math.cos(rad),
    y: cy + r * Math.sin(rad),
  };
}

function describeArc(cx: number, cy: number, r: number, startAngle: number, endAngle: number) {
  const start = polarToCartesian(cx, cy, r, endAngle);
  const end = polarToCartesian(cx, cy, r, startAngle);
  const largeArcFlag = endAngle - startAngle <= 180 ? '0' : '1';
  return `M ${start.x} ${start.y} A ${r} ${r} 0 ${largeArcFlag} 0 ${end.x} ${end.y}`;
}

export const SpeedometerMediaPanel: React.FC<SpeedometerMediaPanelProps> = ({
  telemetry,
  speedLimit,
  obdState,
  isOverSpeed,
  lang,
  t,
  musicSource,
  currentTrack,
  isPlaying,
  trackProgressPct,
  volume,
  onSelectMusicSource,
  onOpenMusicHub,
  onPlayPause,
  onPrevTrack,
  onNextTrack,
  onVolumeChange,
}) => {
  const hasObdData = obdState === 'connected' || obdState === 'demo';
  const isCoolantHot = hasObdData && telemetry.coolantTempC > 102;
  const isCoolantWarm =
    hasObdData && telemetry.coolantTempC >= 98 && telemetry.coolantTempC <= 102;
  const isBatteryLow =
    hasObdData && telemetry.batteryVoltage > 0 && telemetry.batteryVoltage < 12.2;
  const isBatteryCritical =
    hasObdData && telemetry.batteryVoltage > 0 && telemetry.batteryVoltage < 11.7;
  const isHighFuel =
    hasObdData &&
    telemetry.fuelConsumptionLPer100Km !== null &&
    telemetry.fuelConsumptionLPer100Km > 11;
  const isEcoFuel =
    hasObdData &&
    telemetry.fuelConsumptionLPer100Km !== null &&
    telemetry.fuelConsumptionLPer100Km <= 7.0;

  // Track GPS speed limit transitions for smooth pop animation
  const prevLimitRef = useRef<number | null>(speedLimit.limitKmh);
  const [limitSlideDir, setLimitSlideDir] = useState<'up' | 'down' | null>(null);
  const [limitChangeSeq, setLimitChangeSeq] = useState(0);

  useEffect(() => {
    const prev = prevLimitRef.current;
    const next = speedLimit.limitKmh;
    if (prev !== next) {
      setLimitSlideDir(prev !== null && next !== null && next < prev ? 'down' : 'up');
      setLimitChangeSeq((seq) => seq + 1);
      prevLimitRef.current = next;
    }
  }, [speedLimit.limitKmh]);

  const rpmClamped = Math.max(0, Math.min(MAX_RPM, telemetry.rpm));
  const rpmRatio = rpmClamped / MAX_RPM;

  const cx = 120;
  const cy = 112;
  const r = 86;

  const startAngle = ARC_START_DEG + 90;
  const endAngle = startAngle + ARC_SWEEP_DEG;
  const redlineStartAngle = startAngle + (REDLINE_RPM / MAX_RPM) * ARC_SWEEP_DEG;
  const activeRpmEnd = startAngle + Math.max(0.02, rpmRatio) * ARC_SWEEP_DEG;

  const isRedline = rpmClamped >= REDLINE_RPM;
  const limitDisplay = speedLimit.limitKmh !== null ? String(speedLimit.limitKmh) : '--';
  const gearBadge = obdState === 'disconnected' ? 'GPS' : `D${telemetry.gear}`;

  const sourceLabel =
    telemetry.source === 'obd2'
      ? 'OBD2'
      : telemetry.source === 'gps'
      ? 'GPS'
      : 'DEMO';

  const trackTitle = lang === 'ar' ? currentTrack.titleAr : currentTrack.titleEn;
  const trackArtist = lang === 'ar' ? currentTrack.artistAr : currentTrack.artistEn;

  const mediaTintBg =
    musicSource === 'spotify'
      ? 'from-[#1DB954]/14 via-white dark:via-[#161922] to-white dark:to-[#161922]'
      : musicSource === 'ytmusic'
      ? 'from-[#FF0033]/14 via-white dark:via-[#161922] to-white dark:to-[#161922]'
      : 'from-sky-500/14 via-white dark:via-[#161922] to-white dark:to-[#161922]';

  const clusterRingClass = isOverSpeed
    ? 'ring-2 ring-red-500/85'
    : isBatteryCritical
    ? 'ring-2 ring-red-500/80'
    : isBatteryLow
    ? 'ring-2 ring-amber-500/80'
    : '';

  return (
    <section
      aria-label="Speedometer, Vehicle Telemetry & Now Playing"
      className="h-full w-full flex flex-col gap-3 overflow-hidden"
    >
      {/* Top Card (~54%): Unified Apple CarPlay Drive Cluster (Speedometer + Speed Limit + Proton Saga OBD2) */}
      <div
        className={`flex-[54] min-h-0 rounded-[26px] liquid-glass p-3.5 flex items-center gap-3.5 overflow-hidden transition-all ${clusterRingClass}`}
      >
        {/* Left/Start: Crisp Single-Sweep Speedometer & RPM Arc */}
        <div className="w-[45%] h-full min-h-0 flex items-center justify-center relative shrink-0">
          <svg viewBox="0 0 240 206" className="w-full h-full max-h-[210px]">
            <defs>
              <linearGradient id="carplayRpmGrad" x1="0" y1="1" x2="1" y2="0">
                <stop offset="0%" stopColor="#0284C7" />
                <stop offset="70%" stopColor="#06B6D4" />
                <stop offset="100%" stopColor={isRedline ? '#EF4444' : '#38BDF8'} />
              </linearGradient>
            </defs>

            <path
              d={describeArc(cx, cy, r, startAngle, endAngle)}
              fill="none"
              stroke="currentColor"
              className="text-slate-200/90 dark:text-white/[0.08]"
              strokeWidth="12"
              strokeLinecap="round"
            />

            <path
              d={describeArc(cx, cy, r, redlineStartAngle, endAngle)}
              fill="none"
              stroke="#EF4444"
              strokeOpacity="0.28"
              strokeWidth="12"
              strokeLinecap="round"
            />

            <path
              d={describeArc(cx, cy, r, startAngle, activeRpmEnd)}
              fill="none"
              stroke={isRedline ? '#EF4444' : 'url(#carplayRpmGrad)'}
              strokeWidth="12"
              strokeLinecap="round"
            />

            <text
              x={cx}
              y={cy - 4}
              textAnchor="middle"
              dominantBaseline="central"
              className="font-telemetry font-extrabold"
              fontSize="62"
              fill={isOverSpeed ? '#EF4444' : 'currentColor'}
            >
              {telemetry.speedKmh}
            </text>

            <text
              x={cx}
              y={cy + 34}
              textAnchor="middle"
              dominantBaseline="central"
              className="font-bold"
              fontSize="14"
              fill="#94A3B8"
            >
              {t.cockpit.kmh}
            </text>

            <text
              x={cx}
              y={188}
              textAnchor="middle"
              dominantBaseline="central"
              className="font-telemetry font-bold"
              fontSize="13"
              fill={isRedline ? '#EF4444' : '#94A3B8'}
            >
              {telemetry.source === 'gps' && telemetry.rpm === 0
                ? `${sourceLabel} · -- ${t.cockpit.rpm}`
                : `${telemetry.rpm.toLocaleString('en-US')} ${t.cockpit.rpm}`}
            </text>
          </svg>
        </div>

        {/* Right/End: Proton Saga 2025 Branding, Speed Limit Sign & Live OBD2 Metrics */}
        <div className="flex-1 min-w-0 h-full flex flex-col justify-between gap-2 py-0.5">
          {/* Top Row: Speed Limit Sign + Proton Saga Identity */}
          <div className="flex items-center justify-between gap-2.5">
            <div className="flex items-center gap-2 min-w-0">
              <ProtonLogo className="w-8 h-8 shrink-0 drop-shadow-md" />
              <div className="flex flex-col leading-tight min-w-0">
                <ProtonWordmark className="text-[13px]" />
                <span className="text-[11px] font-extrabold text-sky-600 dark:text-cyan-300 truncate">
                  {lang === 'ar' ? 'ساجا 2025' : 'SAGA 2025'} · {gearBadge}
                </span>
              </div>
            </div>

            <div
              key={`sign-ring-${limitChangeSeq}`}
              className={`w-[52px] h-[52px] rounded-full bg-white border-[5px] border-[#DC2626] shadow-md flex items-center justify-center shrink-0 overflow-hidden transition-transform duration-200 ${
                isOverSpeed ? 'scale-105 ring-4 ring-red-500/30' : ''
              } ${limitChangeSeq > 0 ? 'animate-speed-limit-pop' : ''}`}
              aria-label={`${t.cockpit.speedLimit}: ${limitDisplay}`}
              aria-live="polite"
            >
              <span
                key={`limit-val-${limitDisplay}-${limitChangeSeq}`}
                className={`font-telemetry text-[20px] font-extrabold text-slate-950 tracking-tighter leading-none tabular-nums ${
                  limitSlideDir === 'up'
                    ? 'animate-speed-limit-up'
                    : limitSlideDir === 'down'
                    ? 'animate-speed-limit-down'
                    : ''
                }`}
              >
                {limitDisplay}
              </span>
            </div>
          </div>

          {/* Contextual Alert Row (Over-speed or Low Battery) */}
          {isOverSpeed ? (
            <div className="rounded-xl px-2.5 py-1.5 bg-red-500/15 border border-red-500/40 flex items-center gap-2 text-red-600 dark:text-red-400">
              <AlertTriangle className="w-4 h-4 shrink-0" />
              <span className="text-xs font-extrabold truncate">{t.cockpit.overSpeedWarning}</span>
            </div>
          ) : isBatteryLow ? (
            <div
              role="alert"
              className={`rounded-xl px-2.5 py-1.5 flex items-center justify-between gap-2 border ${
                isBatteryCritical
                  ? 'bg-red-600/90 text-white border-red-400/60'
                  : 'bg-amber-500/20 text-amber-900 dark:text-amber-200 border-amber-500/50'
              }`}
            >
              <div className="flex items-center gap-1.5 min-w-0">
                <BatteryWarning className="w-4 h-4 shrink-0" />
                <span className="text-xs font-extrabold truncate">
                  {isBatteryCritical ? t.cockpit.lowBatteryCritical : t.cockpit.lowBatteryWarning}
                </span>
              </div>
              <span className="font-telemetry text-xs font-extrabold tabular-nums shrink-0">
                {telemetry.batteryVoltage.toFixed(1)}V
              </span>
            </div>
          ) : (
            <div className="text-xs font-semibold text-slate-500 dark:text-slate-400 truncate">
              {t.cockpit.laneAssistActive}
            </div>
          )}

          {/* Clean 3-Column OBD2 Telemetry Strip */}
          <div className="pt-2.5 border-t border-slate-300/60 dark:border-white/[0.1] grid grid-cols-3 gap-1.5">
            {/* Coolant */}
            <div className="rounded-xl bg-slate-100/70 dark:bg-white/[0.04] px-2 py-2 flex flex-col items-center text-center">
              <div className="flex items-center gap-1 text-[10.5px] font-bold text-slate-500 dark:text-slate-400">
                <Thermometer
                  className={`w-3.5 h-3.5 shrink-0 ${
                    isCoolantHot
                      ? 'text-red-500'
                      : isCoolantWarm
                      ? 'text-amber-500'
                      : 'text-sky-500 dark:text-cyan-400'
                  }`}
                />
                <span className="truncate">{lang === 'ar' ? 'الحرارة' : 'Temp'}</span>
              </div>
              <div
                className={`font-telemetry text-sm sm:text-base font-extrabold mt-0.5 tabular-nums ${
                  isCoolantHot
                    ? 'text-red-500'
                    : isCoolantWarm
                    ? 'text-amber-500'
                    : 'text-slate-900 dark:text-white'
                }`}
              >
                {hasObdData ? `${telemetry.coolantTempC}°` : '--'}
              </div>
            </div>

            {/* Fuel Consumption */}
            <div className="rounded-xl bg-slate-100/70 dark:bg-white/[0.04] px-2 py-2 flex flex-col items-center text-center">
              <div className="flex items-center gap-1 text-[10.5px] font-bold text-slate-500 dark:text-slate-400">
                <Fuel
                  className={`w-3.5 h-3.5 shrink-0 ${
                    isHighFuel
                      ? 'text-amber-500'
                      : isEcoFuel
                      ? 'text-emerald-500'
                      : 'text-sky-500 dark:text-cyan-400'
                  }`}
                />
                <span className="truncate">{lang === 'ar' ? 'الوقود' : 'Fuel'}</span>
              </div>
              <div
                className={`font-telemetry text-sm sm:text-base font-extrabold mt-0.5 tabular-nums ${
                  isHighFuel
                    ? 'text-amber-500'
                    : isEcoFuel
                    ? 'text-emerald-600 dark:text-emerald-400'
                    : 'text-slate-900 dark:text-white'
                }`}
              >
                {hasObdData
                  ? telemetry.fuelConsumptionLPer100Km !== null
                    ? telemetry.fuelConsumptionLPer100Km.toFixed(1)
                    : telemetry.fuelRateLPerHour.toFixed(1)
                  : '--'}
              </div>
            </div>

            {/* Battery */}
            <div
              className={`rounded-xl px-2 py-2 flex flex-col items-center text-center ${
                isBatteryCritical
                  ? 'bg-red-500/15'
                  : isBatteryLow
                  ? 'bg-amber-500/15'
                  : 'bg-slate-100/70 dark:bg-white/[0.04]'
              }`}
            >
              <div className="flex items-center gap-1 text-[10.5px] font-bold text-slate-500 dark:text-slate-400">
                {isBatteryLow ? (
                  <BatteryWarning
                    className={`w-3.5 h-3.5 shrink-0 ${
                      isBatteryCritical ? 'text-red-500' : 'text-amber-500'
                    }`}
                  />
                ) : (
                  <BatteryCharging className="w-3.5 h-3.5 shrink-0 text-emerald-500" />
                )}
                <span className="truncate">{t.cockpit.battery}</span>
              </div>
              <div
                className={`font-telemetry text-sm sm:text-base font-extrabold mt-0.5 tabular-nums ${
                  isBatteryCritical
                    ? 'text-red-500'
                    : isBatteryLow
                    ? 'text-amber-500'
                    : 'text-slate-900 dark:text-white'
                }`}
              >
                {hasObdData && telemetry.batteryVoltage > 0
                  ? `${telemetry.batteryVoltage.toFixed(1)}V`
                  : '--'}
              </div>
            </div>
          </div>
        </div>
      </div>

      {/* Bottom Card (~46%): Large, Unobstructed Apple CarPlay "Now Playing" Tile */}
      <div className="flex-[46] min-h-0 rounded-[26px] liquid-glass relative overflow-hidden p-4 flex flex-col justify-between gap-2">
        <div
          aria-hidden="true"
          className={`pointer-events-none absolute inset-0 bg-gradient-to-br ${mediaTintBg} opacity-45`}
        />
        <div className="relative z-10 flex flex-col justify-between gap-2 h-full">
          {/* Source Selector + Volume */}
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-1.5">
              {(
                [
                  { id: 'spotify', label: 'Spotify', color: 'text-[#1DB954]' },
                  { id: 'ytmusic', label: 'YT Music', color: 'text-[#FF0033]' },
                  { id: 'bt_audio', label: 'BT', color: 'text-sky-500 dark:text-cyan-400' },
                ] as const
              ).map((src) => (
                <button
                  key={src.id}
                  type="button"
                  onClick={() => onSelectMusicSource(src.id)}
                  className={`min-h-[32px] px-3 rounded-xl text-xs font-extrabold transition-colors cursor-pointer whitespace-nowrap ${
                    musicSource === src.id
                      ? `bg-slate-900/10 dark:bg-white/[0.14] ${src.color}`
                      : 'text-slate-400 dark:text-slate-500 hover:text-slate-700 dark:hover:text-slate-300'
                  }`}
                >
                  {src.label}
                </button>
              ))}
            </div>

            <span className="font-telemetry text-xs font-bold text-slate-500 dark:text-slate-400 tabular-nums">
              {volume}%
            </span>
          </div>

          {/* Now Playing Track Info */}
          <button
            type="button"
            onClick={onOpenMusicHub}
            className="w-full flex items-center gap-3 min-w-0 text-start cursor-pointer group"
          >
            {musicSource === 'spotify' ? (
              <div className="w-12 h-12 rounded-2xl bg-[#11151C] flex items-center justify-center shrink-0 shadow-md transition-transform group-hover:scale-105">
                <SpotifyIcon className="w-9 h-9" />
              </div>
            ) : musicSource === 'ytmusic' ? (
              <div className="w-12 h-12 rounded-2xl bg-[#11151C] flex items-center justify-center shrink-0 shadow-md transition-transform group-hover:scale-105">
                <YouTubeMusicIcon className="w-9 h-9" />
              </div>
            ) : (
              <div
                className="w-12 h-12 rounded-2xl flex items-center justify-center shrink-0 text-white shadow-md transition-transform group-hover:scale-105"
                style={{ backgroundColor: currentTrack.accent }}
              >
                <Music className="w-6 h-6" />
              </div>
            )}
            <div className="min-w-0">
              <div className="text-[15px] font-extrabold text-slate-900 dark:text-white truncate leading-snug">
                {trackTitle}
              </div>
              <div className="text-xs font-semibold text-slate-500 dark:text-slate-400 truncate">
                {trackArtist}
              </div>
            </div>
          </button>

          {/* Thin Progress Bar */}
          <div className="w-full h-1 rounded-full bg-slate-200 dark:bg-white/[0.1] overflow-hidden">
            <div
              className="h-full rounded-full transition-all duration-300"
              style={{ width: `${trackProgressPct}%`, backgroundColor: currentTrack.accent }}
            />
          </div>

          {/* Oversized Driver-Friendly Transport Controls (≥ 48px targets, zero overlap) */}
          <div className="flex items-center justify-between gap-2" dir="ltr">
            <button
              type="button"
              onClick={() => onVolumeChange(-10)}
              aria-label="Volume Down"
              className="w-12 h-12 rounded-2xl bg-slate-100 dark:bg-white/[0.07] hover:bg-slate-200 dark:hover:bg-white/[0.14] text-slate-700 dark:text-slate-200 flex items-center justify-center transition-transform active:scale-90 cursor-pointer"
            >
              <Volume1 className="w-5 h-5" />
            </button>

            <button
              type="button"
              onClick={onPrevTrack}
              aria-label="Previous Track"
              className="w-12 h-12 rounded-2xl bg-slate-100 dark:bg-white/[0.07] hover:bg-slate-200 dark:hover:bg-white/[0.14] text-slate-900 dark:text-white flex items-center justify-center transition-transform active:scale-90 cursor-pointer"
            >
              <SkipBack className="w-5 h-5" />
            </button>

            <button
              type="button"
              onClick={onPlayPause}
              aria-label={isPlaying ? 'Pause' : 'Play'}
              className="w-16 h-12 rounded-2xl bg-slate-900 dark:bg-white text-white dark:text-slate-950 flex items-center justify-center shadow-md transition-transform active:scale-90 cursor-pointer"
            >
              {isPlaying ? <Pause className="w-6 h-6" /> : <Play className="w-6 h-6" />}
            </button>

            <button
              type="button"
              onClick={onNextTrack}
              aria-label="Next Track"
              className="w-12 h-12 rounded-2xl bg-slate-100 dark:bg-white/[0.07] hover:bg-slate-200 dark:hover:bg-white/[0.14] text-slate-900 dark:text-white flex items-center justify-center transition-transform active:scale-90 cursor-pointer"
            >
              <SkipForward className="w-5 h-5" />
            </button>

            <button
              type="button"
              onClick={() => onVolumeChange(10)}
              aria-label="Volume Up"
              className="w-12 h-12 rounded-2xl bg-slate-100 dark:bg-white/[0.07] hover:bg-slate-200 dark:hover:bg-white/[0.14] text-slate-700 dark:text-slate-200 flex items-center justify-center transition-transform active:scale-90 cursor-pointer"
            >
              <Volume2 className="w-5 h-5" />
            </button>
          </div>
        </div>
      </div>
    </section>
  );
};
