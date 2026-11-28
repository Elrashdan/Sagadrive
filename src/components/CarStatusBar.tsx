import React, { useEffect, useState } from 'react';
import {
  AlertTriangle,
  Bell,
  Bluetooth,
  BluetoothOff,
  Fan,
  History,
  Mic,
  Moon,
  Navigation,
  Sun,
} from 'lucide-react';
import { AppLanguage, ObdConnectionState, ThemeMode } from '../types/automotive';
import { Dictionary } from '../i18n/translations';
import { ProtonLogo } from './ProtonLogo';

interface CarStatusBarProps {
  lang: AppLanguage;
  t: Dictionary;
  theme: ThemeMode;
  onToggleTheme: () => void;
  gpsLocked: boolean;
  obdState: ObdConnectionState;
  cabinTempC: number;
  unreadNotificationsCount: number;
  connectionIssueCount: number;
  onGoHome: () => void;
  onOpenClimate: () => void;
  onOpenTripHistory: () => void;
  onOpenNotifications: () => void;
  onOpenDiagnostics: () => void;
  onOpenVoice: () => void;
}

export const CarStatusBar: React.FC<CarStatusBarProps> = ({
  lang,
  t,
  theme,
  onToggleTheme,
  gpsLocked,
  obdState,
  cabinTempC,
  unreadNotificationsCount,
  connectionIssueCount,
  onGoHome,
  onOpenClimate,
  onOpenTripHistory,
  onOpenNotifications,
  onOpenDiagnostics,
  onOpenVoice,
}) => {
  const [timeStr, setTimeStr] = useState('');

  useEffect(() => {
    const update = () => {
      const now = new Date();
      setTimeStr(
        now.toLocaleTimeString(lang === 'ar' ? 'ar-EG' : 'en-US', {
          hour: 'numeric',
          minute: '2-digit',
          hour12: true,
        })
      );
    };
    update();
    const timer = window.setInterval(update, 10000);
    return () => window.clearInterval(timer);
  }, [lang]);

  const obdActive = obdState === 'connected' || obdState === 'demo';

  return (
    <header
      aria-label="Vehicle Status Bar"
      className="h-[48px] w-full shrink-0 px-2.5 sm:px-4 flex items-center justify-between gap-2 sm:gap-3 liquid-glass-topbar border-b border-slate-300/60 dark:border-white/[0.1] select-none z-20 overflow-hidden"
    >
      {/* Start Zone: Brand + Clock + Non-Intrusive Connection Status / Fix Button */}
      <div className="flex items-center gap-2 sm:gap-3 min-w-0 shrink">
        <button
          type="button"
          onClick={onGoHome}
          title="Proton : Direct Drive"
          className="flex items-center gap-2 min-h-[38px] px-1 rounded-xl cursor-pointer transition-transform active:scale-95 shrink-0"
        >
          <ProtonLogo className="w-7 h-7 drop-shadow-sm shrink-0" />
          <span
            dir="ltr"
            className="hidden md:inline font-telemetry text-xs font-extrabold tracking-wide text-slate-900 dark:text-white whitespace-nowrap"
          >
            Proton <span className="text-sky-600 dark:text-cyan-400">: Direct Drive</span>
          </span>
          <span
            aria-hidden="true"
            className="hidden md:inline h-3.5 w-px bg-slate-300/70 dark:bg-white/15 shrink-0"
          />
          <span className="font-telemetry text-[14px] sm:text-[16px] font-extrabold text-slate-900 dark:text-white tracking-tight leading-none tabular-nums whitespace-nowrap">
            {timeStr}
          </span>
        </button>

        {/* Connection Diagnostics Trigger — Cleanly housed in Top Bar (compact on small widths, never overlaps) */}
        <button
          type="button"
          onClick={onOpenDiagnostics}
          title={
            connectionIssueCount > 0
              ? lang === 'ar'
                ? `${connectionIssueCount} مشكلة اتصال · اضغط للإصلاح`
                : `${connectionIssueCount} connection issue(s) · Tap to fix`
              : lang === 'ar'
              ? 'حالة الاتصال مستقرة'
              : 'Connection healthy'
          }
          className={`h-[36px] px-2.5 sm:px-3 rounded-xl flex items-center gap-1.5 text-xs font-extrabold transition-all active:scale-95 cursor-pointer whitespace-nowrap shrink-0 ${
            connectionIssueCount > 0
              ? 'bg-amber-500/20 dark:bg-amber-500/20 text-amber-800 dark:text-amber-300 border border-amber-500/50 hover:bg-amber-500/30'
              : 'bg-slate-200/70 dark:bg-white/[0.06] text-slate-700 dark:text-slate-200 border border-slate-300/60 dark:border-white/[0.08] hover:bg-slate-200 dark:hover:bg-white/[0.12]'
          }`}
        >
          {connectionIssueCount > 0 ? (
            <>
              <AlertTriangle className="w-4 h-4 text-amber-600 dark:text-amber-400 shrink-0" />
              <span className="tabular-nums">{connectionIssueCount}</span>
              <span className="hidden sm:inline">
                {lang === 'ar' ? 'تنبيهات اتصال · إصلاح' : 'Issues · Fix'}
              </span>
            </>
          ) : (
            <>
              <Navigation
                className={`w-3.5 h-3.5 shrink-0 ${
                  gpsLocked ? 'text-emerald-500' : 'text-amber-500'
                }`}
              />
              {obdActive ? (
                <Bluetooth className="w-3.5 h-3.5 text-sky-500 dark:text-cyan-400 shrink-0" />
              ) : (
                <BluetoothOff className="w-3.5 h-3.5 text-slate-400 dark:text-slate-500 shrink-0" />
              )}
              <span className="hidden md:inline text-[11px] font-bold">
                {gpsLocked ? t.status.gpsLocked : t.status.gpsSearching}
              </span>
            </>
          )}
        </button>
      </div>

      {/* End Zone: Large, Well-Spaced Quick Vehicle Controls */}
      <div className="flex items-center gap-1.5 sm:gap-2 shrink-0">
        {/* Cabin Climate Control */}
        <button
          type="button"
          onClick={onOpenClimate}
          title={lang === 'ar' ? 'تكييف المقصورة' : 'Cabin Climate'}
          className="h-[36px] sm:h-[38px] px-2.5 sm:px-3 rounded-xl bg-cyan-500/12 dark:bg-cyan-500/15 hover:bg-cyan-500/25 border border-cyan-500/25 text-sky-700 dark:text-cyan-300 flex items-center justify-center gap-1 cursor-pointer active:scale-95 transition-transform whitespace-nowrap"
        >
          <Fan className="w-4 h-4 shrink-0" />
          <span className="font-telemetry text-xs font-extrabold tabular-nums">
            {cabinTempC}°
          </span>
        </button>

        {/* Trip History & CSV Export */}
        <button
          type="button"
          onClick={onOpenTripHistory}
          title={lang === 'ar' ? 'سجل الرحلات' : 'Trip History'}
          aria-label={lang === 'ar' ? 'سجل الرحلات' : 'Trip History'}
          className="h-[36px] sm:h-[38px] min-w-[36px] sm:min-w-[40px] px-2 sm:px-2.5 rounded-xl bg-slate-200/70 dark:bg-white/[0.07] hover:bg-sky-500/20 text-sky-700 dark:text-cyan-400 flex items-center justify-center gap-1.5 cursor-pointer active:scale-95 transition-transform whitespace-nowrap"
        >
          <History className="w-4 h-4 shrink-0" />
          <span className="hidden md:inline text-xs font-bold text-slate-800 dark:text-slate-200">
            {lang === 'ar' ? 'الرحلات' : 'Trips'}
          </span>
        </button>

        {/* Notifications & Voice Reply */}
        <button
          type="button"
          onClick={onOpenNotifications}
          title={lang === 'ar' ? 'الإشعارات والرد الصوتي' : 'Notifications & Voice Reply'}
          aria-label={lang === 'ar' ? 'الإشعارات والرد الصوتي' : 'Notifications & Voice Reply'}
          className="relative h-[36px] sm:h-[38px] w-[36px] sm:w-[42px] rounded-xl bg-slate-200/70 dark:bg-white/[0.07] hover:bg-sky-500/20 text-sky-700 dark:text-cyan-400 flex items-center justify-center cursor-pointer active:scale-95 transition-transform"
        >
          <Bell className="w-4 h-4" />
          {unreadNotificationsCount > 0 && (
            <span className="absolute -top-1 -end-1 min-w-[17px] h-[17px] px-1 rounded-full bg-red-500 text-white font-telemetry text-[10px] font-extrabold flex items-center justify-center leading-none tabular-nums">
              {unreadNotificationsCount > 9 ? '9+' : unreadNotificationsCount}
            </span>
          )}
        </button>

        {/* Day / Night Mode */}
        <button
          type="button"
          onClick={onToggleTheme}
          title={theme === 'dark' ? t.status.dayMode : t.status.nightMode}
          aria-label={theme === 'dark' ? t.status.dayMode : t.status.nightMode}
          className="hidden sm:flex h-[38px] w-[42px] rounded-xl bg-slate-200/70 dark:bg-white/[0.07] hover:bg-amber-500/20 text-slate-700 dark:text-amber-300 items-center justify-center cursor-pointer active:scale-95 transition-transform"
        >
          {theme === 'dark' ? <Sun className="w-4 h-4" /> : <Moon className="w-4 h-4" />}
        </button>

        {/* Voice Assistant */}
        <button
          type="button"
          onClick={onOpenVoice}
          title={lang === 'ar' ? 'الأوامر الصوتية' : 'Voice Command'}
          aria-label={lang === 'ar' ? 'الأوامر الصوتية' : 'Voice Command'}
          className="h-[36px] sm:h-[38px] px-2.5 sm:px-3 rounded-xl bg-gradient-to-br from-sky-500 to-cyan-500 text-white shadow-md shadow-cyan-500/30 flex items-center justify-center gap-1.5 cursor-pointer active:scale-95 transition-transform whitespace-nowrap"
        >
          <Mic className="w-4 h-4 shrink-0" />
          <span className="hidden lg:inline text-xs font-extrabold">
            {lang === 'ar' ? 'صوتي' : 'Voice'}
          </span>
        </button>
      </div>
    </header>
  );
};
