import React from 'react';
import { Phone, Smartphone } from 'lucide-react';
import { Dictionary } from '../i18n/translations';

interface BottomActionDockProps {
  t: Dictionary;
  onOpenAndroidAuto: () => void;
  onOpenPhone: () => void;
  hasActiveCall: boolean;
}

export const BottomActionDock: React.FC<BottomActionDockProps> = ({
  t,
  onOpenAndroidAuto,
  onOpenPhone,
  hasActiveCall,
}) => {
  return (
    <footer className="w-full h-[58px] shrink-0 px-3 pb-2 pt-1 flex items-center justify-between gap-2.5 bg-[#EEF2F6] dark:bg-[#0B0F17]">
      {/* Primary Full-Width Android Auto Switcher Pill */}
      <button
        type="button"
        onClick={onOpenAndroidAuto}
        className="flex-1 h-[50px] rounded-2xl bg-gradient-to-r from-sky-600 via-cyan-600 to-blue-600 dark:from-cyan-500 dark:via-sky-500 dark:to-blue-600 hover:brightness-110 text-white dark:text-[#041019] font-extrabold text-[16px] sm:text-[17px] tracking-wide flex items-center justify-center gap-2.5 shadow-lg shadow-cyan-500/20 transition-all duration-150 active:scale-[0.99] cursor-pointer whitespace-nowrap px-4"
      >
        <Smartphone className="w-5 h-5 shrink-0" />
        <span className="truncate">{t.cockpit.androidAutoBtn}</span>
      </button>

      {/* End-side Quick Phone Button */}
      <button
        type="button"
        onClick={onOpenPhone}
        className={`h-[50px] px-5 sm:px-7 rounded-2xl font-extrabold text-[15px] sm:text-[16px] flex items-center justify-center gap-2 transition-all duration-150 active:scale-[0.97] cursor-pointer whitespace-nowrap shrink-0 border ${
          hasActiveCall
            ? 'bg-emerald-500 text-slate-950 border-emerald-400 shadow-lg shadow-emerald-500/25'
            : 'bg-white dark:bg-[#151B26] hover:bg-slate-100 dark:hover:bg-[#1D2636] text-slate-900 dark:text-white border-slate-300 dark:border-[#283449]'
        }`}
      >
        <Phone className="w-5 h-5 shrink-0 text-emerald-600 dark:text-emerald-400" />
        <span>{t.cockpit.phoneBtn}</span>
      </button>
    </footer>
  );
};
