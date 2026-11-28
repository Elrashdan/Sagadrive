import React, { useEffect, useState } from 'react';
import {
  AlertTriangle,
  Bell,
  Bluetooth,
  BluetoothOff,
  Fan,
  Gauge,
  History,
  LayoutGrid,
  Mic,
  Moon,
  Navigation,
  Sun,
} from 'lucide-react';
import {
  AppLanguage,
  MusicSource,
  NavTab,
  ObdConnectionState,
  ThemeMode,
} from '../types/automotive';
import { Dictionary } from '../i18n/translations';
import {
  AndroidAutoIcon,
  ChromeIcon,
  PhoneAppIcon,
  SettingsAppIcon,
  SpotifyIcon,
  YouTubeIcon,
  YouTubeMusicIcon,
} from './AppBrandIcons';
import { ProtonLogo } from './ProtonLogo';

interface CarPlayDockProps {
  activeTab: NavTab;
  onSelectTab: (tab: NavTab) => void;
  lang: AppLanguage;
  t: Dictionary;
  theme: ThemeMode;
  onToggleTheme: () => void;
  gpsLocked: boolean;
  obdState: ObdConnectionState;
  musicSource: MusicSource;
  cabinTempC: number;
  hasActiveCall: boolean;
  unreadNotificationsCount: number;
  connectionIssueCount: number;
  onOpenMusicHub: () => void;
  onOpenClimate: () => void;
  onOpenTripHistory: () => void;
  onOpenAndroidAuto: () => void;
  onOpenVoice: () => void;
  onOpenNotifications: () => void;
  onOpenDiagnostics: () => void;
}

export const CarPlayDock: React.FC<CarPlayDockProps> = ({
  activeTab,
  onSelectTab,
  lang,
  t,
  theme,
  onToggleTheme,
  gpsLocked,
  obdState,
  musicSource,
  cabinTempC,
  hasActiveCall,
  unreadNotificationsCount,
  connectionIssueCount,
  onOpenMusicHub,
  onOpenClimate,
  onOpenTripHistory,
  onOpenAndroidAuto,
  onOpenVoice,
  onOpenNotifications,
  onOpenDiagnostics,
}) => {
  const [timeStr, setTimeStr] = useState('');

  useEffect(() => {
    const update = () => {
      const now = new Date();
      setTimeStr(
        now
          .toLocaleTimeString(lang === 'ar' ? 'ar-EG' : 'en-US', {
            hour: 'numeric',
            minute: '2-digit',
            hour12: true,
          })
          .replace(/\s?(AM|PM|ص|م)/g, '')
      );
    };
    update();
    const timer = window.setInterval(update, 10000);
    return () => window.clearInterval(timer);
  }, [lang]);

  const obdActive = obdState === 'connected' || obdState === 'demo';

  return (
    <aside
      aria-label="CarPlay Dock"
      className="w-[92px] sm:w-[102px] h-full shrink-0 py-2.5 px-2.5 flex flex-col items-center justify-between gap-2 overflow-hidden liquid-glass-dock border-e border-white/50 dark:border-white/[0.12] select-none z-20"
    >
      {/* Top Status Cluster: Proton Crest + Clock + Auto-Diagnostics Status */}
      <div className="flex flex-col items-center gap-1 w-full shrink-0">
        <button
          type="button"
          onClick={() => onSelectTab('cockpit')}
          title="Proton Saga 2025"
          className="cursor-pointer transition-transform active:scale-90 mb-0.5"
        >
          <ProtonLogo className="w-7 h-7 drop-shadow-md" />
        </button>
        <div className="font-telemetry text-[16px] font-extrabold tracking-tight text-slate-900 dark:text-white leading-none tabular-nums">
          {timeStr}
        </div>
        <button
          type="button"
          onClick={onOpenDiagnostics}
          title={
            connectionIssueCount > 0
              ? lang === 'ar'
                ? `${connectionIssueCount} مشكلة اتصال مكتشفة`
                : `${connectionIssueCount} connection issue(s) detected`
              : lang === 'ar'
              ? 'فحص حالة الاتصال'
              : 'Connection Health'
          }
          className={`mt-0.5 px-2 py-1 rounded-lg flex items-center justify-center gap-1.5 cursor-pointer transition-colors ${
            connectionIssueCount > 0
              ? 'bg-amber-500/20 text-amber-600 dark:text-amber-300 ring-1 ring-amber-500/45'
              : 'hover:bg-slate-200/60 dark:hover:bg-white/[0.08]'
          }`}
        >
          {connectionIssueCount > 0 ? (
            <>
              <AlertTriangle className="w-3.5 h-3.5 text-amber-500 shrink-0" />
              <span className="font-telemetry text-[11px] font-extrabold tabular-nums">
                {connectionIssueCount}
              </span>
            </>
          ) : (
            <>
              <Navigation
                className={`w-3.5 h-3.5 ${gpsLocked ? 'text-emerald-500' : 'text-amber-500'}`}
                aria-label={gpsLocked ? t.status.gpsLocked : t.status.gpsSearching}
              />
              {obdActive ? (
                <Bluetooth className="w-3.5 h-3.5 text-sky-500 dark:text-cyan-400" />
              ) : (
                <BluetoothOff className="w-3.5 h-3.5 text-slate-400 dark:text-slate-600" />
              )}
            </>
          )}
        </button>
      </div>

      {/* Center: Clean Vertical Single-Column App Icons */}
      <nav className="flex-1 min-h-0 w-full flex flex-col items-center justify-center gap-2 overflow-y-auto auto-scroll py-1">
        {/* Cockpit Dashboard */}
        <button
          type="button"
          onClick={() => onSelectTab('cockpit')}
          title={t.tabs.cockpit}
          aria-label={t.tabs.cockpit}
          className={`w-[46px] h-[46px] shrink-0 rounded-[15px] flex items-center justify-center transition-all duration-150 active:scale-90 cursor-pointer ${
            activeTab === 'cockpit'
              ? 'bg-gradient-to-br from-sky-400 to-cyan-500 text-white shadow-lg shadow-cyan-500/35 ring-2 ring-white/45'
              : 'liquid-glass-tile text-sky-600 dark:text-cyan-400'
          }`}
        >
          <Gauge className="w-6 h-6" />
        </button>

        {/* Spotify / YouTube Music Real Brand Icon */}
        <button
          type="button"
          onClick={onOpenMusicHub}
          title={musicSource === 'ytmusic' ? 'YouTube Music' : 'Spotify'}
          aria-label={musicSource === 'ytmusic' ? 'YouTube Music' : 'Spotify'}
          className="w-[46px] h-[46px] shrink-0 rounded-[15px] liquid-glass-tile hover:scale-105 flex items-center justify-center transition-transform active:scale-90 cursor-pointer"
        >
          {musicSource === 'ytmusic' ? (
            <YouTubeMusicIcon className="w-8 h-8" />
          ) : (
            <SpotifyIcon className="w-8 h-8" />
          )}
        </button>

        {/* YouTube Real Brand Icon */}
        <button
          type="button"
          onClick={() => onSelectTab('youtube')}
          title={t.tabs.youtube}
          aria-label={t.tabs.youtube}
          className={`w-[46px] h-[46px] shrink-0 rounded-[15px] liquid-glass-tile flex items-center justify-center transition-all active:scale-90 cursor-pointer ${
            activeTab === 'youtube' ? 'ring-2 ring-red-500' : 'hover:scale-105'
          }`}
        >
          <YouTubeIcon className="w-8 h-8" />
        </button>

        {/* Chrome Browser Real Brand Icon */}
        <button
          type="button"
          onClick={() => onSelectTab('browser')}
          title={t.tabs.browser}
          aria-label={t.tabs.browser}
          className={`w-[46px] h-[46px] shrink-0 rounded-[15px] liquid-glass-tile flex items-center justify-center transition-all active:scale-90 cursor-pointer ${
            activeTab === 'browser' ? 'ring-2 ring-sky-500' : 'hover:scale-105'
          }`}
        >
          <ChromeIcon className="w-8 h-8" />
        </button>

        {/* Phone Real CarPlay Green Icon */}
        <button
          type="button"
          onClick={() => onSelectTab('apps')}
          title={t.cockpit.phoneBtn}
          aria-label={t.cockpit.phoneBtn}
          className={`w-[46px] h-[46px] shrink-0 rounded-[15px] flex items-center justify-center transition-all active:scale-90 cursor-pointer shadow-md overflow-hidden ${
            hasActiveCall || activeTab === 'apps' ? 'ring-2 ring-emerald-400 scale-105' : 'hover:scale-105'
          }`}
        >
          <PhoneAppIcon className="w-[46px] h-[46px]" />
        </button>

        {/* Android Auto / SAGA LINK Bridge Icon */}
        <button
          type="button"
          onClick={onOpenAndroidAuto}
          title={t.cockpit.androidAutoBtn}
          aria-label={t.cockpit.androidAutoBtn}
          className="w-[46px] h-[46px] shrink-0 rounded-[15px] liquid-glass-tile ring-1 ring-sky-500/35 dark:ring-cyan-400/35 hover:scale-105 flex items-center justify-center transition-transform active:scale-90 cursor-pointer shadow-md"
        >
          <AndroidAutoIcon className="w-9 h-9" />
        </button>
      </nav>

      {/* Bottom Controls: Clean Aligned 2-Column Grid (Zero Crowding, Zero Overflow) */}
      <div className="flex flex-col items-center gap-2 w-full shrink-0 pt-1 border-t border-slate-300/40 dark:border-white/[0.08]">
        {/* Full-Width Cabin Climate Button */}
        <button
          type="button"
          onClick={onOpenClimate}
          title={lang === 'ar' ? 'تكييف المقصورة' : 'Cabin Climate'}
          className="w-full h-[34px] rounded-xl bg-cyan-500/12 dark:bg-cyan-500/15 hover:bg-cyan-500/25 border border-cyan-500/20 text-sky-700 dark:text-cyan-300 flex items-center justify-center gap-1.5 cursor-pointer active:scale-95 transition-transform"
        >
          <Fan className="w-4 h-4 shrink-0" />
          <span className="font-telemetry text-xs font-extrabold tabular-nums">
            {cabinTempC}°
          </span>
        </button>

        {/* Row 1: Notifications + Trip History */}
        <div className="grid grid-cols-2 gap-2 w-full">
          <button
            type="button"
            onClick={onOpenNotifications}
            title={lang === 'ar' ? 'الإشعارات والرد الصوتي' : 'Notifications & Voice Reply'}
            aria-label={lang === 'ar' ? 'الإشعارات والرد الصوتي' : 'Notifications & Voice Reply'}
            className="relative h-[36px] w-full rounded-xl bg-slate-100/90 dark:bg-[#1C202B] hover:bg-sky-500/20 text-slate-800 dark:text-white flex items-center justify-center cursor-pointer active:scale-95 transition-transform"
          >
            <Bell className="w-4 h-4 text-sky-600 dark:text-cyan-400" />
            {unreadNotificationsCount > 0 && (
              <span className="absolute -top-1 -end-1 min-w-[16px] h-[16px] px-1 rounded-full bg-red-500 text-white font-telemetry text-[10px] font-extrabold flex items-center justify-center leading-none tabular-nums">
                {unreadNotificationsCount > 9 ? '9+' : unreadNotificationsCount}
              </span>
            )}
          </button>

          <button
            type="button"
            onClick={onOpenTripHistory}
            title={lang === 'ar' ? 'سجل الرحلات' : 'Trip History'}
            aria-label={lang === 'ar' ? 'سجل الرحلات' : 'Trip History'}
            className="h-[36px] w-full rounded-xl bg-slate-100/90 dark:bg-[#1C202B] hover:bg-sky-500/20 text-sky-600 dark:text-cyan-400 flex items-center justify-center active:scale-95 transition-transform cursor-pointer"
          >
            <History className="w-4 h-4" />
          </button>
        </div>

        {/* Row 2: Theme + Settings */}
        <div className="grid grid-cols-2 gap-2 w-full">
          <button
            type="button"
            onClick={onToggleTheme}
            title={theme === 'dark' ? t.status.dayMode : t.status.nightMode}
            aria-label={theme === 'dark' ? t.status.dayMode : t.status.nightMode}
            className="h-[36px] w-full rounded-xl bg-slate-100/90 dark:bg-[#1C202B] hover:bg-amber-500/15 text-slate-700 dark:text-amber-300 flex items-center justify-center active:scale-95 transition-transform cursor-pointer"
          >
            {theme === 'dark' ? <Sun className="w-4 h-4" /> : <Moon className="w-4 h-4" />}
          </button>

          <button
            type="button"
            onClick={() => onSelectTab('settings')}
            title={t.tabs.settings}
            aria-label={t.tabs.settings}
            className={`h-[36px] w-full rounded-xl bg-slate-100/90 dark:bg-[#1C202B] flex items-center justify-center active:scale-95 transition-transform cursor-pointer ${
              activeTab === 'settings' ? 'ring-2 ring-cyan-400' : ''
            }`}
          >
            <SettingsAppIcon className="w-5 h-5" />
          </button>
        </div>

        {/* Row 3: Voice Command + Home Grid */}
        <div className="grid grid-cols-2 gap-2 w-full">
          <button
            type="button"
            onClick={onOpenVoice}
            title={lang === 'ar' ? 'الأوامر الصوتية' : 'Voice Command'}
            aria-label={lang === 'ar' ? 'الأوامر الصوتية' : 'Voice Command'}
            className="h-[38px] w-full rounded-xl bg-gradient-to-br from-sky-500 to-cyan-500 text-white shadow-md shadow-cyan-500/35 flex items-center justify-center transition-transform hover:scale-105 active:scale-95 cursor-pointer"
          >
            <Mic className="w-4 h-4" />
          </button>

          <button
            type="button"
            onClick={() => onSelectTab(activeTab === 'cockpit' ? 'apps' : 'cockpit')}
            title={activeTab === 'cockpit' ? t.tabs.apps : t.tabs.cockpit}
            aria-label={activeTab === 'cockpit' ? t.tabs.apps : t.tabs.cockpit}
            className="h-[38px] w-full rounded-xl bg-slate-200/80 dark:bg-white/[0.08] hover:bg-slate-300 dark:hover:bg-white/[0.14] text-slate-800 dark:text-white flex items-center justify-center transition-transform active:scale-95 cursor-pointer"
          >
            <LayoutGrid className="w-4 h-4" />
          </button>
        </div>
      </div>
    </aside>
  );
};
