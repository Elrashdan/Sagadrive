import React from 'react';
import { Camera, Radar, VolumeX, AlertTriangle } from 'lucide-react';
import { ActiveRadarAlert } from '../services/radarAlertService';
import { AppLanguage } from '../types/automotive';

interface RadarAlertBannerProps {
  alert: ActiveRadarAlert | null;
  lang: AppLanguage;
  onDismiss: (radarId: string) => void;
}

export const RadarAlertBanner: React.FC<RadarAlertBannerProps> = ({
  alert,
  lang,
  onDismiss,
}) => {
  if (!alert) return null;

  const isDanger = alert.severity === 'danger';
  const isImminent = alert.severity === 'imminent';
  const proximityPct = Math.max(8, Math.min(100, Math.round(((800 - alert.distanceMeters) / 800) * 100)));

  const typeLabel = (() => {
    if (lang === 'ar') {
      switch (alert.radar.type) {
        case 'fixed':
          return 'رادار ثابت أمامك';
        case 'mobile':
          return 'رادار متحرك أمامك';
        case 'redlight':
          return 'كاميرا إشارة وسرعة';
        case 'average':
          return 'منطقة متوسط السرعة';
      }
    }
    switch (alert.radar.type) {
      case 'fixed':
        return 'Fixed Speed Camera Ahead';
      case 'mobile':
        return 'Mobile Radar Trap Ahead';
      case 'redlight':
        return 'Red Light & Speed Camera';
      case 'average':
        return 'Average Speed Zone';
    }
  })();

  return (
    <div className="fixed top-3 inset-x-4 z-40 flex justify-center pointer-events-none">
      <div
        role="alert"
        className={`pointer-events-auto w-full max-w-2xl rounded-2xl border shadow-2xl backdrop-blur-md overflow-hidden transition-all duration-200 ${
          isDanger
            ? 'bg-red-950/95 border-red-400 text-white shadow-red-600/35'
            : isImminent
            ? 'bg-[#1C1408]/95 border-amber-400 text-white shadow-amber-500/25'
            : 'bg-[#101A2B]/95 border-cyan-400/70 text-white shadow-cyan-500/20'
        }`}
      >
        <div className="px-4 py-2.5 flex items-center justify-between gap-3">
          {/* Start: Camera Icon + Radar Details */}
          <div className="flex items-center gap-3 min-w-0">
            <div
              className={`w-12 h-12 rounded-xl flex items-center justify-center shrink-0 border ${
                isDanger
                  ? 'bg-red-500 text-white border-red-300'
                  : isImminent
                  ? 'bg-amber-500 text-slate-950 border-amber-300'
                  : 'bg-cyan-500/20 text-cyan-300 border-cyan-400/40'
              }`}
            >
              {isDanger ? <AlertTriangle className="w-6 h-6" /> : <Camera className="w-6 h-6" />}
            </div>

            <div className="min-w-0 text-start">
              <div className="flex items-center gap-2">
                <Radar className="w-3.5 h-3.5 text-amber-300 shrink-0" />
                <span className="text-xs font-extrabold uppercase tracking-wide text-amber-300 truncate">
                  {typeLabel}
                </span>
              </div>
              <div className="text-sm sm:text-base font-extrabold truncate">
                {lang === 'ar' ? alert.radar.labelAr : alert.radar.labelEn}
              </div>
              {alert.isOverLimit && (
                <div className="text-xs font-extrabold text-red-300 mt-0.5">
                  {lang === 'ar'
                    ? 'خفف السرعة فوراً — تتجاوز سرعة الرادار!'
                    : 'SLOW DOWN — Exceeding radar speed limit!'}
                </div>
              )}
            </div>
          </div>

          {/* End: Distance Countdown + Speed Limit Sign + Mute Button */}
          <div className="flex items-center gap-3 shrink-0">
            <div className="text-end">
              <div className="font-telemetry text-2xl font-extrabold leading-none tabular-nums">
                {alert.distanceMeters}
                <span className="text-xs font-bold ms-1 text-slate-300">
                  {lang === 'ar' ? 'م' : 'm'}
                </span>
              </div>
              <div className="text-[10px] font-bold text-slate-300 mt-0.5">
                {lang === 'ar' ? 'المسافة للرادار' : 'Distance'}
              </div>
            </div>

            {/* Compact European Speed Limit Circle */}
            <div className="w-12 h-12 rounded-full bg-white border-[4px] border-[#DC2626] flex items-center justify-center shrink-0 shadow">
              <span className="font-telemetry text-lg font-extrabold text-slate-950 leading-none tabular-nums">
                {alert.radar.speedLimitKmh}
              </span>
            </div>

            <button
              type="button"
              onClick={() => onDismiss(alert.radar.id)}
              title={lang === 'ar' ? 'كتم هذا التنبيه' : 'Dismiss alert'}
              aria-label={lang === 'ar' ? 'كتم هذا التنبيه' : 'Dismiss alert'}
              className="min-h-[44px] min-w-[44px] rounded-xl bg-white/10 hover:bg-white/20 text-white flex items-center justify-center cursor-pointer active:scale-95"
            >
              <VolumeX className="w-5 h-5" />
            </button>
          </div>
        </div>

        {/* Proximity Countdown Bar */}
        <div className="w-full h-1.5 bg-black/40">
          <div
            className={`h-full transition-all duration-200 ${
              isDanger ? 'bg-red-500' : isImminent ? 'bg-amber-400' : 'bg-cyan-400'
            }`}
            style={{ width: `${proximityPct}%` }}
          />
        </div>
      </div>
    </div>
  );
};
