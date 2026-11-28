import React, { useEffect, useState } from 'react';
import {
  Bluetooth,
  BluetoothOff,
  Gauge,
  Globe,
  LayoutGrid,
  Moon,
  Navigation,
  Settings,
  Sun,
  Youtube,
} from 'lucide-react';
import { AppLanguage, NavTab, ObdConnectionState, ThemeMode } from '../types/automotive';
import { Dictionary } from '../i18n/translations';

interface TopNavBarProps {
  activeTab: NavTab;
  onSelectTab: (tab: NavTab) => void;
  lang: AppLanguage;
  t: Dictionary;
  theme: ThemeMode;
  onToggleTheme: () => void;
  gpsLocked: boolean;
  obdState: ObdConnectionState;
  onOpenObdSettings: () => void;
}

export const TopNavBar: React.FC<TopNavBarProps> = ({
  activeTab,
  onSelectTab,
  lang,
  t,
  theme,
  onToggleTheme,
  gpsLocked,
  obdState,
  onOpenObdSettings,
}) => {
  const [clockText, setClockText] = useState('');

  useEffect(() => {
    const updateClock = () => {
      const now = new Date();
      const formatted = now.toLocaleTimeString(lang === 'ar' ? 'ar-EG' : 'en-US', {
        hour: 'numeric',
        minute: '2-digit',
        hour12: true,
      });
      setClockText(formatted);
    };
    updateClock();
    const timer = window.setInterval(updateClock, 10000);
    return () => window.clearInterval(timer);
  }, [lang]);

  const tabs: Array<{ id: NavTab; label: string; icon: React.ReactNode }> = [
    { id: 'cockpit', label: t.tabs.cockpit, icon: <Gauge className="w-5 h-5 shrink-0" /> },
    { id: 'youtube', label: t.tabs.youtube, icon: <Youtube className="w-5 h-5 shrink-0" /> },
    { id: 'browser', label: t.tabs.browser, icon: <Globe className="w-5 h-5 shrink-0" /> },
    { id: 'apps', label: t.tabs.apps, icon: <LayoutGrid className="w-5 h-5 shrink-0" /> },
    { id: 'settings', label: t.tabs.settings, icon: <Settings className="w-5 h-5 shrink-0" /> },
  ];

  const obdLabel =
    obdState === 'connected'
      ? t.status.obdConnected
      : obdState === 'demo'
      ? t.status.obdDemo
      : obdState === 'connecting'
      ? t.status.obdConnecting
      : t.status.obdDisconnected;

  const obdActive = obdState === 'connected' || obdState === 'demo';

  return (
    <header className="w-full h-[60px] shrink-0 px-3 flex items-center justify-between gap-3 bg-white dark:bg-[#111722] border-b border-slate-200 dark:border-[#222C3E]">
      {/* Start Zone: 5 Large Touch Tab Buttons (automatically mirrors in RTL) */}
      <nav
        aria-label="Primary Head Unit Navigation"
        className="flex items-center justify-start gap-2 overflow-x-auto no-scrollbar"
      >
        {tabs.map((tab) => {
          const isActive = activeTab === tab.id;
          return (
            <button
              key={tab.id}
              type="button"
              onClick={() => onSelectTab(tab.id)}
              className={`min-h-[46px] px-4 rounded-xl flex items-center gap-2 text-[15px] font-bold whitespace-nowrap shrink-0 transition-all duration-150 active:scale-[0.97] cursor-pointer focus-visible:outline-2 focus-visible:outline-cyan-400 ${
                isActive
                  ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#081018] shadow-sm shadow-cyan-500/25'
                  : 'bg-slate-100 dark:bg-[#192130] text-slate-700 dark:text-slate-200 hover:bg-slate-200 dark:hover:bg-[#222D40] border border-slate-200/80 dark:border-[#273348]'
              }`}
            >
              {tab.icon}
              <span>{tab.label}</span>
            </button>
          );
        })}
      </nav>

      {/* End Zone: Compact Status Cluster (Digital Clock, GPS, OBD2, Day/Night) */}
      <div className="flex items-center justify-end gap-2.5 shrink-0">
        {/* GPS Status */}
        <div
          className={`hidden sm:flex items-center gap-1.5 text-xs font-bold whitespace-nowrap ${
            gpsLocked
              ? 'text-emerald-600 dark:text-emerald-400'
              : 'text-amber-600 dark:text-amber-400'
          }`}
          title={gpsLocked ? t.status.gpsLocked : t.status.gpsSearching}
        >
          <Navigation className="w-4 h-4 shrink-0" />
          <span>{gpsLocked ? 'GPS' : t.status.gpsSearching}</span>
        </div>

        <span aria-hidden="true" className="hidden sm:inline text-slate-300 dark:text-slate-700">
          ·
        </span>

        {/* OBD2 Bluetooth Status Button (taps straight to OBD2 settings) */}
        <button
          type="button"
          onClick={onOpenObdSettings}
          className={`min-h-[42px] px-3 rounded-xl flex items-center gap-1.5 text-xs font-bold whitespace-nowrap shrink-0 transition-colors cursor-pointer border ${
            obdActive
              ? 'bg-cyan-50 dark:bg-cyan-500/12 border-cyan-300 dark:border-cyan-500/35 text-cyan-800 dark:text-cyan-300'
              : 'bg-slate-100 dark:bg-[#1A2231] border-slate-200 dark:border-[#2A3548] text-slate-500 dark:text-slate-400'
          }`}
        >
          {obdActive ? (
            <Bluetooth className="w-4 h-4 shrink-0" />
          ) : (
            <BluetoothOff className="w-4 h-4 shrink-0" />
          )}
          <span>{obdLabel}</span>
        </button>

        {/* 12h Digital Clock */}
        <div className="font-telemetry text-base font-extrabold tracking-tight text-slate-900 dark:text-white px-2 whitespace-nowrap tabular-nums">
          {clockText}
        </div>

        {/* Day/Night Theme Toggle */}
        <button
          type="button"
          onClick={onToggleTheme}
          aria-label={theme === 'dark' ? t.status.dayMode : t.status.nightMode}
          title={theme === 'dark' ? t.status.dayMode : t.status.nightMode}
          className="min-h-[44px] min-w-[44px] px-2.5 rounded-xl flex items-center justify-center bg-slate-100 dark:bg-[#192130] hover:bg-slate-200 dark:hover:bg-[#232E42] border border-slate-200 dark:border-[#273348] text-slate-700 dark:text-amber-300 transition-all active:scale-95 cursor-pointer"
        >
          {theme === 'dark' ? <Sun className="w-5 h-5" /> : <Moon className="w-5 h-5 text-sky-700" />}
        </button>
      </div>
    </header>
  );
};
