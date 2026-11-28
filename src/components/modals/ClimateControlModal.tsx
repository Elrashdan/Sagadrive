import React from 'react';
import {
  Fan,
  Flame,
  Minus,
  Plus,
  RefreshCw,
  Snowflake,
  Wind,
  X,
} from 'lucide-react';
import { AppLanguage } from '../../types/automotive';

export type AirflowMode = 'face' | 'face_feet' | 'feet' | 'defrost';

export interface ClimateState {
  tempC: number;
  fanSpeed: number; // 0 (OFF) to 5 (MAX)
  acOn: boolean;
  autoMode: boolean;
  recirculate: boolean;
  frontDefrost: boolean;
  rearDefrost: boolean;
  airflow: AirflowMode;
}

interface ClimateControlModalProps {
  open: boolean;
  lang: AppLanguage;
  climate: ClimateState;
  onChange: (next: ClimateState) => void;
  onClose: () => void;
}

export const ClimateControlModal: React.FC<ClimateControlModalProps> = ({
  open,
  lang,
  climate,
  onChange,
  onClose,
}) => {
  if (!open) return null;

  const isCold = climate.tempC <= 20;
  const isWarm = climate.tempC >= 25;
  const tempDisplay =
    climate.tempC <= 16 ? 'LO' : climate.tempC >= 28 ? 'HI' : `${climate.tempC}°C`;

  const update = (patch: Partial<ClimateState>) => onChange({ ...climate, ...patch });

  const airflowOptions: Array<{ id: AirflowMode; labelAr: string; labelEn: string }> = [
    { id: 'face', labelAr: 'الوجه', labelEn: 'Face' },
    { id: 'face_feet', labelAr: 'الوجه والأقدام', labelEn: 'Bi-Level' },
    { id: 'feet', labelAr: 'الأقدام', labelEn: 'Floor' },
    { id: 'defrost', labelAr: 'الزجاج الأمامي', labelEn: 'Windshield' },
  ];

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="climate-modal-title"
      className="fixed inset-0 z-50 bg-black/70 backdrop-blur-md flex items-center justify-center p-4"
    >
      <div className="w-full max-w-2xl rounded-[30px] liquid-glass shadow-2xl p-5 flex flex-col gap-5">
        {/* Header */}
        <div className="flex items-center justify-between gap-3">
          <div className="flex items-center gap-3">
            <div
              className={`w-11 h-11 rounded-2xl flex items-center justify-center ${
                isWarm
                  ? 'bg-amber-500/15 text-amber-500'
                  : 'bg-cyan-500/15 text-sky-600 dark:text-cyan-400'
              }`}
            >
              {isWarm ? <Flame className="w-6 h-6" /> : <Snowflake className="w-6 h-6" />}
            </div>
            <div className="text-start">
              <h2
                id="climate-modal-title"
                className="text-lg font-extrabold text-slate-900 dark:text-white"
              >
                {lang === 'ar' ? 'تكييف ومناخ المقصورة · Proton Saga' : 'Cabin Climate Control · Proton Saga'}
              </h2>
              <div className="text-xs font-semibold text-slate-500 dark:text-slate-400">
                {climate.fanSpeed === 0
                  ? lang === 'ar'
                    ? 'المروحة متوقفة'
                    : 'Climate System Off'
                  : `${climate.acOn ? 'A/C ON' : 'VENT'} · ${
                      lang === 'ar' ? `المروحة ${climate.fanSpeed}/5` : `Fan ${climate.fanSpeed}/5`
                    }`}
              </div>
            </div>
          </div>

          <button
            type="button"
            onClick={onClose}
            aria-label="Close"
            className="w-11 h-11 rounded-full bg-slate-100 dark:bg-white/[0.08] hover:bg-slate-200 dark:hover:bg-white/[0.14] text-slate-700 dark:text-white flex items-center justify-center cursor-pointer active:scale-90"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Temperature & Fan Controls Row */}
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
          {/* Temperature Stepper */}
          <div
            className={`rounded-3xl p-4 flex flex-col items-center justify-between gap-3 border transition-colors ${
              isWarm
                ? 'bg-amber-500/10 border-amber-500/30'
                : isCold
                ? 'bg-cyan-500/10 border-cyan-500/30'
                : 'bg-slate-50 dark:bg-[#1B202C] border-slate-200 dark:border-white/[0.06]'
            }`}
          >
            <span className="text-xs font-bold text-slate-500 dark:text-slate-400">
              {lang === 'ar' ? 'درجة الحرارة' : 'Cabin Temperature'}
            </span>
            <div className="flex items-center justify-between w-full gap-3" dir="ltr">
              <button
                type="button"
                onClick={() => update({ tempC: Math.max(16, climate.tempC - 1), autoMode: false })}
                aria-label="Decrease temperature"
                className="w-14 h-14 rounded-2xl bg-white dark:bg-[#11151E] hover:bg-sky-50 dark:hover:bg-cyan-500/20 text-sky-600 dark:text-cyan-400 shadow flex items-center justify-center cursor-pointer active:scale-90"
              >
                <Minus className="w-6 h-6" />
              </button>

              <span
                className={`font-telemetry text-4xl font-extrabold tabular-nums ${
                  isWarm
                    ? 'text-amber-500'
                    : isCold
                    ? 'text-sky-600 dark:text-cyan-400'
                    : 'text-slate-900 dark:text-white'
                }`}
              >
                {tempDisplay}
              </span>

              <button
                type="button"
                onClick={() => update({ tempC: Math.min(28, climate.tempC + 1), autoMode: false })}
                aria-label="Increase temperature"
                className="w-14 h-14 rounded-2xl bg-white dark:bg-[#11151E] hover:bg-amber-50 dark:hover:bg-amber-500/20 text-amber-500 shadow flex items-center justify-center cursor-pointer active:scale-90"
              >
                <Plus className="w-6 h-6" />
              </button>
            </div>
          </div>

          {/* Fan Speed Segmented Stepper */}
          <div className="rounded-3xl p-4 bg-slate-50 dark:bg-[#1B202C] border border-slate-200 dark:border-white/[0.06] flex flex-col justify-between gap-3">
            <div className="flex items-center justify-between text-xs font-bold text-slate-500 dark:text-slate-400">
              <span className="flex items-center gap-1.5">
                <Fan className="w-4 h-4 text-sky-600 dark:text-cyan-400" />
                <span>{lang === 'ar' ? 'سرعة المروحة' : 'Fan Speed'}</span>
              </span>
              <span className="font-telemetry text-slate-900 dark:text-white">
                {climate.fanSpeed === 0 ? 'OFF' : `${climate.fanSpeed} / 5`}
              </span>
            </div>

            <div className="grid grid-cols-6 gap-1.5" dir="ltr">
              {[0, 1, 2, 3, 4, 5].map((lvl) => {
                const active = climate.fanSpeed >= lvl && lvl > 0;
                const isOffActive = lvl === 0 && climate.fanSpeed === 0;
                return (
                  <button
                    key={lvl}
                    type="button"
                    onClick={() => update({ fanSpeed: lvl, autoMode: false })}
                    className={`h-14 rounded-xl font-telemetry text-sm font-extrabold transition-all cursor-pointer active:scale-95 ${
                      isOffActive
                        ? 'bg-red-500 text-white'
                        : active
                        ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                        : 'bg-white dark:bg-[#11151E] text-slate-500 dark:text-slate-400 border border-slate-200 dark:border-white/[0.06]'
                    }`}
                  >
                    {lvl === 0 ? 'OFF' : lvl}
                  </button>
                );
              })}
            </div>
          </div>
        </div>

        {/* Climate Quick Toggles: A/C, AUTO, Recirculate, Front & Rear Defrost */}
        <div className="grid grid-cols-2 sm:grid-cols-5 gap-2">
          <button
            type="button"
            onClick={() => update({ acOn: !climate.acOn, fanSpeed: climate.fanSpeed === 0 ? 2 : climate.fanSpeed })}
            className={`min-h-[54px] px-3 rounded-2xl font-extrabold text-sm flex items-center justify-center gap-1.5 cursor-pointer active:scale-95 transition-colors ${
              climate.acOn
                ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                : 'bg-slate-100 dark:bg-[#1B202C] text-slate-700 dark:text-slate-300'
            }`}
          >
            <Snowflake className="w-4 h-4 shrink-0" />
            <span>A/C</span>
          </button>

          <button
            type="button"
            onClick={() =>
              update({
                autoMode: !climate.autoMode,
                acOn: true,
                fanSpeed: 3,
                tempC: 21,
              })
            }
            className={`min-h-[54px] px-3 rounded-2xl font-extrabold text-sm flex items-center justify-center cursor-pointer active:scale-95 transition-colors ${
              climate.autoMode
                ? 'bg-emerald-500 text-slate-950'
                : 'bg-slate-100 dark:bg-[#1B202C] text-slate-700 dark:text-slate-300'
            }`}
          >
            AUTO
          </button>

          <button
            type="button"
            onClick={() => update({ recirculate: !climate.recirculate })}
            className={`min-h-[54px] px-3 rounded-2xl font-extrabold text-xs flex items-center justify-center gap-1.5 cursor-pointer active:scale-95 transition-colors ${
              climate.recirculate
                ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                : 'bg-slate-100 dark:bg-[#1B202C] text-slate-700 dark:text-slate-300'
            }`}
          >
            <RefreshCw className="w-4 h-4 shrink-0" />
            <span className="truncate">{lang === 'ar' ? 'تدوير داخلي' : 'Recirc'}</span>
          </button>

          <button
            type="button"
            onClick={() => update({ frontDefrost: !climate.frontDefrost })}
            className={`min-h-[54px] px-3 rounded-2xl font-extrabold text-xs flex items-center justify-center gap-1.5 cursor-pointer active:scale-95 transition-colors ${
              climate.frontDefrost
                ? 'bg-amber-500 text-slate-950'
                : 'bg-slate-100 dark:bg-[#1B202C] text-slate-700 dark:text-slate-300'
            }`}
          >
            <Wind className="w-4 h-4 shrink-0" />
            <span className="truncate">{lang === 'ar' ? 'أمامي' : 'Front'}</span>
          </button>

          <button
            type="button"
            onClick={() => update({ rearDefrost: !climate.rearDefrost })}
            className={`min-h-[54px] px-3 rounded-2xl font-extrabold text-xs flex items-center justify-center gap-1.5 cursor-pointer active:scale-95 transition-colors ${
              climate.rearDefrost
                ? 'bg-amber-500 text-slate-950'
                : 'bg-slate-100 dark:bg-[#1B202C] text-slate-700 dark:text-slate-300'
            }`}
          >
            <Flame className="w-4 h-4 shrink-0" />
            <span className="truncate">{lang === 'ar' ? 'خلفي' : 'Rear'}</span>
          </button>
        </div>

        {/* Airflow Direction Selector */}
        <div className="grid grid-cols-4 gap-2">
          {airflowOptions.map((opt) => {
            const active = climate.airflow === opt.id;
            return (
              <button
                key={opt.id}
                type="button"
                onClick={() => update({ airflow: opt.id })}
                className={`min-h-[46px] px-2 rounded-2xl text-xs font-extrabold cursor-pointer transition-colors ${
                  active
                    ? 'bg-slate-900 dark:bg-white text-white dark:text-slate-950'
                    : 'bg-slate-100 dark:bg-[#1B202C] text-slate-600 dark:text-slate-300 hover:bg-slate-200 dark:hover:bg-[#242B3B]'
                }`}
              >
                {lang === 'ar' ? opt.labelAr : opt.labelEn}
              </button>
            );
          })}
        </div>
      </div>
    </div>
  );
};
