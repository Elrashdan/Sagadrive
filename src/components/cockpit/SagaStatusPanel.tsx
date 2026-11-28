import React, { useEffect, useRef, useState } from 'react';
import {
  AlertTriangle,
  BatteryCharging,
  BatteryWarning,
  Fuel,
  Thermometer,
} from 'lucide-react';
import {
  AppLanguage,
  MusicSource,
  NavTab,
  Obd2Telemetry,
  ObdConnectionState,
  RoadSpeedLimitState,
} from '../../types/automotive';
import { Dictionary } from '../../i18n/translations';
import { ProtonLogo, ProtonWordmark } from '../ProtonLogo';
import {
  AndroidAutoIcon,
  GooglePlayStoreIcon,
  SpotifyIcon,
  YouTubeIcon,
  YouTubeMusicIcon,
} from '../AppBrandIcons';

interface SagaStatusPanelProps {
  telemetry: Obd2Telemetry;
  speedLimit: RoadSpeedLimitState;
  obdState: ObdConnectionState;
  isOverSpeed: boolean;
  lang: AppLanguage;
  t: Dictionary;
  onOpenAndroidAuto: () => void;
  onOpenPlayStore: () => void;
  onSelectTab: (tab: NavTab) => void;
  onOpenMusicApp: (source: MusicSource) => void;
}

export const SagaStatusPanel: React.FC<SagaStatusPanelProps> = ({
  telemetry,
  speedLimit,
  obdState,
  isOverSpeed,
  lang,
  t,
  onOpenAndroidAuto,
  onOpenPlayStore,
  onSelectTab,
  onOpenMusicApp,
}) => {
  const hasObdData = obdState === 'connected' || obdState === 'demo';
  const isCoolantHot = hasObdData && telemetry.coolantTempC > 102;
  const isCoolantWarm =
    hasObdData && telemetry.coolantTempC >= 98 && telemetry.coolantTempC <= 102;
  const isBatteryLow = hasObdData && telemetry.batteryVoltage > 0 && telemetry.batteryVoltage < 12.2;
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

  // Track GPS speed limit transitions so values smoothly fade & slide up/down on change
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

  const laneDuration =
    telemetry.speedKmh <= 2
      ? '0s'
      : `${Math.max(0.22, Math.min(1.8, 38 / Math.max(12, telemetry.speedKmh))).toFixed(2)}s`;

  const limitDisplay = speedLimit.limitKmh !== null ? String(speedLimit.limitKmh) : '--';
  const gearBadge = obdState === 'disconnected' ? 'GPS' : `D${telemetry.gear}`;

  const secondaryQuickIcons = [
    {
      id: 'play-store',
      label: lang === 'ar' ? 'المتجر' : 'Play Store',
      icon: <GooglePlayStoreIcon className="w-8 h-8" />,
      onClick: onOpenPlayStore,
    },
    {
      id: 'youtube',
      label: 'YouTube',
      icon: <YouTubeIcon className="w-8 h-8" />,
      onClick: () => onSelectTab('youtube'),
    },
    {
      id: 'spotify',
      label: 'Spotify',
      icon: <SpotifyIcon className="w-8 h-8" />,
      onClick: () => onOpenMusicApp('spotify'),
    },
    {
      id: 'ytmusic',
      label: 'YT Music',
      icon: <YouTubeMusicIcon className="w-8 h-8" />,
      onClick: () => onOpenMusicApp('ytmusic'),
    },
  ];

  const panelRingClass = isOverSpeed
    ? 'ring-2 ring-red-500/85'
    : isBatteryCritical
    ? 'ring-2 ring-red-500/80'
    : isBatteryLow
    ? 'ring-2 ring-amber-500/80'
    : '';

  return (
    <section
      aria-label="Proton Saga 2025 Status"
      className={`h-full w-full rounded-[28px] liquid-glass p-3.5 flex flex-col justify-between gap-2 overflow-hidden transition-all duration-200 ${panelRingClass}`}
    >
      {/* Top Row: Animated European Speed Limit Sign + Prominent PROTON SAGA 2025 Chrome Branding */}
      <div className="flex items-center justify-between gap-2.5 shrink-0">
        <div className="flex items-center gap-2.5 min-w-0">
          <div
            key={`sign-ring-${limitChangeSeq}`}
            className={`w-[58px] h-[58px] rounded-full bg-white border-[5.5px] border-[#DC2626] shadow-md flex items-center justify-center shrink-0 overflow-hidden relative transition-transform duration-200 ${
              isOverSpeed ? 'scale-105 ring-4 ring-red-500/30' : ''
            } ${limitChangeSeq > 0 ? 'animate-speed-limit-pop' : ''}`}
            aria-label={`${t.cockpit.speedLimit}: ${limitDisplay}`}
            aria-live="polite"
          >
            <span
              key={`limit-val-${limitDisplay}-${limitChangeSeq}`}
              className={`font-telemetry text-[22px] font-extrabold text-slate-950 tracking-tighter leading-none tabular-nums ${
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

          <div className="min-w-0 text-start">
            <div className="flex items-center gap-2">
              <ProtonLogo className="w-8 h-8 shrink-0 drop-shadow-md" />
              <div className="flex flex-col leading-none min-w-0">
                <ProtonWordmark className="text-[13px]" />
                <span className="text-[11px] font-extrabold text-sky-600 dark:text-cyan-300 mt-0.5 truncate">
                  {lang === 'ar' ? 'ساجا 2025' : 'SAGA 2025'}
                </span>
              </div>
            </div>
            {isOverSpeed ? (
              <div className="mt-1 inline-flex items-center gap-1 text-[11px] font-extrabold text-red-600 dark:text-red-400">
                <AlertTriangle className="w-3.5 h-3.5 shrink-0" />
                <span className="truncate">{t.cockpit.overSpeedWarning}</span>
              </div>
            ) : (
              <div className="mt-1 text-[11px] font-semibold text-slate-500 dark:text-slate-400 truncate">
                {t.cockpit.laneAssistActive} · {gearBadge}
              </div>
            )}
          </div>
        </div>
      </div>

      {/* Low Battery Warning Banner (triggers automatically when OBD2 voltage < 12.2V) */}
      {isBatteryLow && (
        <div
          role="alert"
          className={`shrink-0 rounded-2xl px-3 py-1.5 flex items-center justify-between gap-2 border transition-colors ${
            isBatteryCritical
              ? 'bg-red-600/90 text-white border-red-400/60 shadow-md shadow-red-600/25'
              : 'bg-amber-500/20 dark:bg-amber-500/20 text-amber-900 dark:text-amber-200 border-amber-500/55'
          }`}
        >
          <div className="flex items-center gap-2 min-w-0 text-start">
            <BatteryWarning
              className={`w-4 h-4 shrink-0 ${
                isBatteryCritical ? 'text-white' : 'text-amber-600 dark:text-amber-400'
              }`}
            />
            <div className="min-w-0 leading-tight">
              <div className="text-[11px] font-extrabold truncate">
                {isBatteryCritical ? t.cockpit.lowBatteryCritical : t.cockpit.lowBatteryWarning}
              </div>
              <div
                className={`text-[10px] font-semibold truncate ${
                  isBatteryCritical ? 'text-red-100' : 'text-amber-800/80 dark:text-amber-300/80'
                }`}
              >
                {t.cockpit.lowBatterySub}
              </div>
            </div>
          </div>
          <span
            className={`font-telemetry text-xs font-extrabold tabular-nums shrink-0 px-2 py-0.5 rounded-lg ${
              isBatteryCritical
                ? 'bg-black/25 text-white'
                : 'bg-amber-500/25 text-amber-950 dark:text-amber-200'
            }`}
          >
            {telemetry.batteryVoltage.toFixed(1)}V
          </span>
        </div>
      )}

      {/* Center: Seamless White Proton Saga 2025 & Perspective Lane Lines */}
      <div className="relative flex-1 min-h-0 w-full flex items-center justify-center overflow-hidden">
        <svg
          viewBox="0 0 260 212"
          className="w-full h-full max-h-[210px]"
          role="img"
          aria-label="Proton Saga 2025 lane guide view"
        >
          <defs>
            <linearGradient id="laneGlowCyan" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="#06B6D4" stopOpacity="0.06" />
              <stop offset="50%" stopColor="#22D3EE" stopOpacity="0.88" />
              <stop offset="100%" stopColor="#38BDF8" stopOpacity="0.98" />
            </linearGradient>
            <linearGradient id="laneGlowRed" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="#EF4444" stopOpacity="0.1" />
              <stop offset="50%" stopColor="#F87171" stopOpacity="0.9" />
              <stop offset="100%" stopColor="#EF4444" stopOpacity="1" />
            </linearGradient>
            <linearGradient id="headlightCone" x1="0" y1="1" x2="0" y2="0">
              <stop offset="0%" stopColor={isOverSpeed ? '#FCA5A5' : '#BAE6FD'} stopOpacity="0.4" />
              <stop offset="100%" stopColor={isOverSpeed ? '#EF4444' : '#38BDF8'} stopOpacity="0" />
            </linearGradient>
            <linearGradient id="sagaBodyWhite" x1="0" y1="0" x2="1" y2="0">
              <stop offset="0%" stopColor="#CBD5E1" />
              <stop offset="22%" stopColor="#F8FAFC" />
              <stop offset="50%" stopColor="#FFFFFF" />
              <stop offset="78%" stopColor="#F8FAFC" />
              <stop offset="100%" stopColor="#CBD5E1" />
            </linearGradient>
            <linearGradient id="sagaGlass" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="#1E293B" />
              <stop offset="100%" stopColor="#0F172A" />
            </linearGradient>
          </defs>

          <polygon
            points="78,8 182,8 236,206 24,206"
            fill={isOverSpeed ? 'rgba(239, 68, 68, 0.08)' : 'rgba(6, 182, 212, 0.07)'}
          />

          <g className={isOverSpeed ? 'animate-overspeed-glow' : ''}>
            <line
              x1="78"
              y1="10"
              x2="28"
              y2="204"
              stroke={isOverSpeed ? 'url(#laneGlowRed)' : 'url(#laneGlowCyan)'}
              strokeWidth="4"
              strokeLinecap="round"
            />
            <line
              x1="182"
              y1="10"
              x2="232"
              y2="204"
              stroke={isOverSpeed ? 'url(#laneGlowRed)' : 'url(#laneGlowCyan)'}
              strokeWidth="4"
              strokeLinecap="round"
            />
          </g>

          <line
            x1="130"
            y1="12"
            x2="130"
            y2="202"
            stroke={isOverSpeed ? 'rgba(239,68,68,0.4)' : 'rgba(56,189,248,0.3)'}
            strokeWidth="2.2"
            strokeDasharray="14 18"
            className={telemetry.speedKmh > 2 ? 'animate-lane-flow' : ''}
            style={{ ['--lane-duration' as string]: laneDuration }}
          />

          <polygon points="103,60 84,10 123,10 114,60" fill="url(#headlightCone)" />
          <polygon points="157,60 176,10 137,10 146,60" fill="url(#headlightCone)" />
          <ellipse cx="130" cy="122" rx="41" ry="66" fill="rgba(2, 6, 23, 0.42)" />

          <g transform="translate(130, 120)">
            <path d="M-33,-22 L-42,-16 L-40,-10 L-32,-14 Z" fill="#F1F5F9" stroke="#94A3B8" strokeWidth="1" />
            <path d="M33,-22 L42,-16 L40,-10 L32,-14 Z" fill="#F1F5F9" stroke="#94A3B8" strokeWidth="1" />
            <path
              d="M -25,-60 C -12,-64 12,-64 25,-60 C 31,-56 34,-44 34,-27 L 35,33 C 35,48 31,56 24,60 C 12,63 -12,63 -24,60 C -31,56 -35,48 -35,33 L -34,-27 C -34,-44 -31,-56 -25,-60 Z"
              fill="url(#sagaBodyWhite)"
              stroke="#94A3B8"
              strokeWidth="1.3"
            />
            <path d="M-19,-54 L-22,-26" stroke="#CBD5E1" strokeWidth="1.1" fill="none" />
            <path d="M19,-54 L22,-26" stroke="#CBD5E1" strokeWidth="1.1" fill="none" />
            <path d="M-14,-60 Q0,-62 14,-60" stroke="#334155" strokeWidth="2.2" fill="none" strokeLinecap="round" />
            <path d="M-28,-52 Q-22,-58 -15,-57" stroke="#E0F2FE" strokeWidth="2.8" fill="none" strokeLinecap="round" />
            <path d="M28,-52 Q22,-58 15,-57" stroke="#E0F2FE" strokeWidth="2.8" fill="none" strokeLinecap="round" />
            <path
              d="M -26,-25 C -10,-31 10,-31 26,-25 L 22,-7 C 8,-10 -8,-10 -22,-7 Z"
              fill="url(#sagaGlass)"
              stroke="#475569"
              strokeWidth="1"
            />
            <path
              d="M -22,-6 C -8,-9 8,-9 22,-6 L 21,22 C 8,25 -8,25 -21,22 Z"
              fill="#FFFFFF"
              stroke="#CBD5E1"
              strokeWidth="1"
            />
            <path
              d="M -21,23 C -8,26 8,26 21,23 L 25,39 C 10,43 -10,43 -25,39 Z"
              fill="url(#sagaGlass)"
              stroke="#475569"
              strokeWidth="1"
            />
            <path d="M-29,-21 L-24,-6 L-23,21 L-28,34 C-31,17 -31,-5 -29,-21 Z" fill="#1E293B" />
            <path d="M29,-21 L24,-6 L23,21 L28,34 C31,17 31,-5 29,-21 Z" fill="#1E293B" />
            <path
              d="M-27,55 Q-18,60 -10,58"
              stroke={isOverSpeed ? '#FF3B30' : '#EF4444'}
              strokeWidth="3.2"
              fill="none"
              strokeLinecap="round"
            />
            <path
              d="M27,55 Q18,60 10,58"
              stroke={isOverSpeed ? '#FF3B30' : '#EF4444'}
              strokeWidth="3.2"
              fill="none"
              strokeLinecap="round"
            />
          </g>
        </svg>
      </div>

      {/* OBD2 Telemetry Row (Coolant · Current Consumption · Battery) */}
      <div className="pt-2 border-t border-slate-300/60 dark:border-white/[0.1] grid grid-cols-3 divide-x rtl:divide-x-reverse divide-slate-300/60 dark:divide-white/[0.1] shrink-0">
        {/* Coolant Temp */}
        <div className="px-1.5 flex flex-col items-center text-center">
          <div className="flex items-center gap-1 text-[10.5px] font-semibold text-slate-600 dark:text-slate-300">
            <Thermometer
              className={`w-3.5 h-3.5 shrink-0 ${
                isCoolantHot
                  ? 'text-red-500'
                  : isCoolantWarm
                  ? 'text-amber-500'
                  : 'text-sky-500 dark:text-cyan-400'
              }`}
            />
            <span className="truncate">{t.cockpit.coolantTemp}</span>
          </div>
          <div
            className={`font-telemetry text-base font-extrabold mt-0.5 tabular-nums ${
              isCoolantHot
                ? 'text-red-500'
                : isCoolantWarm
                ? 'text-amber-500'
                : 'text-slate-900 dark:text-white'
            }`}
          >
            {hasObdData ? `${telemetry.coolantTempC}°C` : '--'}
          </div>
        </div>

        {/* Current Consumption (PID 0111 + PID 010D) */}
        <div className="px-1.5 flex flex-col items-center text-center">
          <div className="flex items-center gap-1 text-[10.5px] font-semibold text-slate-600 dark:text-slate-300">
            <Fuel
              className={`w-3.5 h-3.5 shrink-0 ${
                isHighFuel
                  ? 'text-amber-500'
                  : isEcoFuel
                  ? 'text-emerald-500'
                  : 'text-sky-500 dark:text-cyan-400'
              }`}
            />
            <span className="truncate">{t.cockpit.currentConsumption}</span>
          </div>
          <div
            className={`font-telemetry text-base font-extrabold mt-0.5 tabular-nums flex items-baseline gap-0.5 ${
              isHighFuel
                ? 'text-amber-500'
                : isEcoFuel
                ? 'text-emerald-600 dark:text-emerald-400'
                : 'text-slate-900 dark:text-white'
            }`}
          >
            {hasObdData ? (
              <>
                <span>
                  {telemetry.fuelConsumptionLPer100Km !== null
                    ? telemetry.fuelConsumptionLPer100Km.toFixed(1)
                    : telemetry.fuelRateLPerHour.toFixed(1)}
                </span>
                <span className="text-[9.5px] font-bold text-slate-500 dark:text-slate-400">
                  {telemetry.fuelConsumptionLPer100Km !== null
                    ? t.cockpit.fuelUnitL100
                    : t.cockpit.fuelUnitLph}
                </span>
              </>
            ) : (
              <span>--</span>
            )}
          </div>
        </div>

        {/* Battery Voltage with Low Battery Warning state */}
        <div
          className={`px-1.5 flex flex-col items-center text-center rounded-xl transition-colors ${
            isBatteryCritical
              ? 'bg-red-500/15'
              : isBatteryLow
              ? 'bg-amber-500/15'
              : ''
          }`}
        >
          <div className="flex items-center gap-1 text-[10.5px] font-semibold text-slate-600 dark:text-slate-300">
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
            className={`font-telemetry text-base font-extrabold mt-0.5 tabular-nums ${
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

      {/* Main Screen Liquid Glass Quick-Launch Strip with Prominent Large Android Auto Logo */}
      <div className="pt-1.5 flex items-stretch gap-1.5 shrink-0">
        {/* Featured Larger Android Auto Switch Tile */}
        <button
          type="button"
          onClick={onOpenAndroidAuto}
          title={t.cockpit.androidAutoBtn}
          aria-label={t.cockpit.androidAutoBtn}
          className="flex-[1.55] min-w-0 liquid-glass-tile rounded-2xl py-1.5 px-2 flex flex-col items-center justify-center gap-1 ring-1 ring-sky-500/35 dark:ring-cyan-400/35 transition-transform duration-150 hover:scale-[1.04] active:scale-92 cursor-pointer"
        >
          <AndroidAutoIcon className="w-11 h-11 drop-shadow-md" />
          <span className="text-[10px] font-extrabold text-sky-700 dark:text-cyan-300 leading-none truncate max-w-full">
            {lang === 'ar' ? 'أندرويد أوتو' : 'Android Auto'}
          </span>
        </button>

        {/* Secondary Real-Icon Quick Apps: Play Store, YouTube, Spotify, YT Music */}
        <div className="flex-[3.45] grid grid-cols-4 gap-1.5 min-w-0">
          {secondaryQuickIcons.map((item) => (
            <button
              key={item.id}
              type="button"
              onClick={item.onClick}
              title={item.label}
              aria-label={item.label}
              className="liquid-glass-tile rounded-2xl py-1.5 px-1 flex flex-col items-center justify-center gap-1 transition-transform duration-150 hover:scale-[1.04] active:scale-92 cursor-pointer"
            >
              {item.icon}
              <span className="text-[9.5px] font-extrabold text-slate-800 dark:text-slate-100 leading-none truncate max-w-full">
                {item.label}
              </span>
            </button>
          ))}
        </div>
      </div>
    </section>
  );
};
