import React from 'react';
import {
  Music,
  Pause,
  Play,
  SkipBack,
  SkipForward,
  Volume1,
  Volume2,
} from 'lucide-react';
import { AppLanguage, MediaTrack, MusicSource, Obd2Telemetry } from '../../types/automotive';
import { Dictionary } from '../../i18n/translations';
import { SpotifyIcon, YouTubeMusicIcon } from '../AppBrandIcons';

interface SpeedometerMediaPanelProps {
  telemetry: Obd2Telemetry;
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
  const rpmClamped = Math.max(0, Math.min(MAX_RPM, telemetry.rpm));
  const rpmRatio = rpmClamped / MAX_RPM;

  const cx = 130;
  const cy = 118;
  const r = 92;

  const startAngle = ARC_START_DEG + 90;
  const endAngle = startAngle + ARC_SWEEP_DEG;
  const redlineStartAngle = startAngle + (REDLINE_RPM / MAX_RPM) * ARC_SWEEP_DEG;
  const activeRpmEnd = startAngle + Math.max(0.02, rpmRatio) * ARC_SWEEP_DEG;

  const isRedline = rpmClamped >= REDLINE_RPM;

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

  return (
    <section
      aria-label="Speedometer & Now Playing"
      className="h-full w-full flex flex-col gap-3 overflow-hidden"
    >
      {/* Top (~56%): Ultra-Clean Single-Sweep Liquid Glass Speedometer & RPM Arc */}
      <div
        className={`flex-[56] min-h-0 rounded-[28px] liquid-glass p-3 flex flex-col items-center justify-center relative overflow-hidden transition-all ${
          isOverSpeed ? 'ring-2 ring-red-500/85' : ''
        }`}
      >
        <svg viewBox="0 0 260 218" className="w-full h-full max-h-[240px]">
          <defs>
            <linearGradient id="carplayRpmGrad" x1="0" y1="1" x2="1" y2="0">
              <stop offset="0%" stopColor="#0284C7" />
              <stop offset="70%" stopColor="#06B6D4" />
              <stop offset="100%" stopColor={isRedline ? '#EF4444' : '#38BDF8'} />
            </linearGradient>
          </defs>

          {/* Clean Base Track */}
          <path
            d={describeArc(cx, cy, r, startAngle, endAngle)}
            fill="none"
            stroke="currentColor"
            className="text-slate-200/90 dark:text-white/[0.08]"
            strokeWidth="12"
            strokeLinecap="round"
          />

          {/* Subtle Redline Zone (> 5500 RPM) */}
          <path
            d={describeArc(cx, cy, r, redlineStartAngle, endAngle)}
            fill="none"
            stroke="#EF4444"
            strokeOpacity="0.28"
            strokeWidth="12"
            strokeLinecap="round"
          />

          {/* Active RPM Sweep */}
          <path
            d={describeArc(cx, cy, r, startAngle, activeRpmEnd)}
            fill="none"
            stroke={isRedline ? '#EF4444' : 'url(#carplayRpmGrad)'}
            strokeWidth="12"
            strokeLinecap="round"
          />

          {/* Giant Crisp Digital Speed Readout */}
          <text
            x={cx}
            y={cy - 4}
            textAnchor="middle"
            dominantBaseline="central"
            className="font-telemetry font-extrabold"
            fontSize="66"
            fill={isOverSpeed ? '#EF4444' : 'currentColor'}
          >
            {telemetry.speedKmh}
          </text>

          <text
            x={cx}
            y={cy + 36}
            textAnchor="middle"
            dominantBaseline="central"
            className="font-bold"
            fontSize="14"
            fill="#94A3B8"
          >
            {t.cockpit.kmh}
          </text>

          {/* Clean Numeric RPM Readout */}
          <text
            x={cx}
            y={198}
            textAnchor="middle"
            dominantBaseline="central"
            className="font-telemetry font-bold"
            fontSize="14"
            fill={isRedline ? '#EF4444' : '#94A3B8'}
          >
            {telemetry.source === 'gps' && telemetry.rpm === 0
              ? `OBD2 -- ${t.cockpit.rpm}`
              : `${telemetry.rpm.toLocaleString('en-US')} ${t.cockpit.rpm}`}
          </text>
        </svg>

        <div className="absolute top-3.5 end-4 font-telemetry text-[11px] font-bold text-slate-400 dark:text-slate-500">
          {sourceLabel}
        </div>
      </div>

      {/* Bottom (~44%): Liquid Glass CarPlay "Now Playing" Tile */}
      <div
        className={`flex-[44] min-h-0 rounded-[28px] liquid-glass relative overflow-hidden p-4 flex flex-col justify-between gap-2`}
      >
        <div
          aria-hidden="true"
          className={`pointer-events-none absolute inset-0 bg-gradient-to-br ${mediaTintBg} opacity-45`}
        />
        <div className="relative z-10 flex flex-col justify-between gap-2 h-full">
        {/* Minimal Source Switcher + Volume */}
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-1">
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
                className={`px-2.5 py-1 rounded-full text-xs font-extrabold transition-colors cursor-pointer whitespace-nowrap ${
                  musicSource === src.id
                    ? `bg-slate-900/8 dark:bg-white/[0.12] ${src.color}`
                    : 'text-slate-400 dark:text-slate-500 hover:text-slate-700 dark:hover:text-slate-300'
                }`}
              >
                {src.label}
              </button>
            ))}
          </div>

          <span className="font-telemetry text-xs font-bold text-slate-400 tabular-nums">
            {volume}%
          </span>
        </div>

        {/* Now Playing Track Info (taps open Spotify / YT Music Hub) */}
        <button
          type="button"
          onClick={onOpenMusicHub}
          className="w-full flex items-center gap-3 min-w-0 text-start cursor-pointer group"
        >
          {musicSource === 'spotify' ? (
            <div className="w-11 h-11 rounded-2xl bg-[#11151C] flex items-center justify-center shrink-0 shadow-md transition-transform group-hover:scale-105">
              <SpotifyIcon className="w-9 h-9" />
            </div>
          ) : musicSource === 'ytmusic' ? (
            <div className="w-11 h-11 rounded-2xl bg-[#11151C] flex items-center justify-center shrink-0 shadow-md transition-transform group-hover:scale-105">
              <YouTubeMusicIcon className="w-9 h-9" />
            </div>
          ) : (
            <div
              className="w-11 h-11 rounded-2xl flex items-center justify-center shrink-0 text-white shadow-md transition-transform group-hover:scale-105"
              style={{ backgroundColor: currentTrack.accent }}
            >
              <Music className="w-5 h-5" />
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

        {/* Sleek Thin Progress Bar */}
        <div className="w-full h-1 rounded-full bg-slate-200 dark:bg-white/[0.1] overflow-hidden">
          <div
            className="h-full rounded-full transition-all duration-300"
            style={{ width: `${trackProgressPct}%`, backgroundColor: currentTrack.accent }}
          />
        </div>

        {/* Calm, Large CarPlay Transport Controls */}
        <div className="flex items-center justify-between gap-1.5" dir="ltr">
          <button
            type="button"
            onClick={() => onVolumeChange(-10)}
            aria-label="Volume Down"
            className="w-11 h-11 rounded-full bg-slate-100 dark:bg-white/[0.06] hover:bg-slate-200 dark:hover:bg-white/[0.12] text-slate-600 dark:text-slate-300 flex items-center justify-center transition-transform active:scale-90 cursor-pointer"
          >
            <Volume1 className="w-5 h-5" />
          </button>

          <button
            type="button"
            onClick={onPrevTrack}
            aria-label="Previous Track"
            className="w-11 h-11 rounded-full bg-slate-100 dark:bg-white/[0.06] hover:bg-slate-200 dark:hover:bg-white/[0.12] text-slate-900 dark:text-white flex items-center justify-center transition-transform active:scale-90 cursor-pointer"
          >
            <SkipBack className="w-5 h-5" />
          </button>

          <button
            type="button"
            onClick={onPlayPause}
            aria-label={isPlaying ? 'Pause' : 'Play'}
            className="w-14 h-12 rounded-full bg-slate-900 dark:bg-white text-white dark:text-slate-950 flex items-center justify-center shadow-md transition-transform active:scale-90 cursor-pointer"
          >
            {isPlaying ? <Pause className="w-5 h-5" /> : <Play className="w-5 h-5" />}
          </button>

          <button
            type="button"
            onClick={onNextTrack}
            aria-label="Next Track"
            className="w-11 h-11 rounded-full bg-slate-100 dark:bg-white/[0.06] hover:bg-slate-200 dark:hover:bg-white/[0.12] text-slate-900 dark:text-white flex items-center justify-center transition-transform active:scale-90 cursor-pointer"
          >
            <SkipForward className="w-5 h-5" />
          </button>

          <button
            type="button"
            onClick={() => onVolumeChange(10)}
            aria-label="Volume Up"
            className="w-11 h-11 rounded-full bg-slate-100 dark:bg-white/[0.06] hover:bg-slate-200 dark:hover:bg-white/[0.12] text-slate-600 dark:text-slate-300 flex items-center justify-center transition-transform active:scale-90 cursor-pointer"
          >
            <Volume2 className="w-5 h-5" />
          </button>
        </div>
        </div>
      </div>
    </section>
  );
};
