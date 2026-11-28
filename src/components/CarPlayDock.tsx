import React from 'react';
import { Gauge } from 'lucide-react';
import { AppLanguage, MusicSource, NavTab } from '../types/automotive';
import { Dictionary } from '../i18n/translations';
import {
  AndroidAutoIcon,
  ChromeIcon,
  GoogleMapsIcon,
  PhoneAppIcon,
  SettingsAppIcon,
  SpotifyIcon,
  YouTubeIcon,
  YouTubeMusicIcon,
} from './AppBrandIcons';

interface CarPlayDockProps {
  activeTab: NavTab;
  isMapFullscreen: boolean;
  onSelectTab: (tab: NavTab) => void;
  onOpenMapsFullscreen: () => void;
  lang: AppLanguage;
  t: Dictionary;
  musicSource: MusicSource;
  hasActiveCall: boolean;
  onOpenMusicHub: () => void;
  onOpenAndroidAuto: () => void;
}

interface DockItem {
  id: string;
  label: string;
  active: boolean;
  featured?: boolean;
  activeRingClass: string;
  icon: React.ReactNode;
  onClick: () => void;
}

export const CarPlayDock: React.FC<CarPlayDockProps> = ({
  activeTab,
  isMapFullscreen,
  onSelectTab,
  onOpenMapsFullscreen,
  lang,
  t,
  musicSource,
  hasActiveCall,
  onOpenMusicHub,
  onOpenAndroidAuto,
}) => {
  // Focused strictly on real, practical automotive apps for 7-inch displays:
  // Home, Google Maps, Android Auto (runs real Spotify/Waze/Maps from phone), YouTube, Music, Phone, Browser, Settings.
  const dockItems: DockItem[] = [
    {
      id: 'cockpit',
      label: lang === 'ar' ? 'الرئيسية' : 'Home',
      active: activeTab === 'cockpit' && !isMapFullscreen,
      activeRingClass: 'ring-2 ring-cyan-400 bg-cyan-500/15 dark:bg-cyan-500/20',
      icon: (
        <div
          className={`w-11 h-11 sm:w-12 sm:h-12 rounded-[15px] flex items-center justify-center transition-colors ${
            activeTab === 'cockpit' && !isMapFullscreen
              ? 'bg-gradient-to-br from-sky-400 to-cyan-500 text-white shadow-md shadow-cyan-500/35'
              : 'bg-slate-200/80 dark:bg-white/[0.08] text-sky-600 dark:text-cyan-400'
          }`}
        >
          <Gauge className="w-6 h-6 sm:w-7 sm:h-7" />
        </div>
      ),
      onClick: () => onSelectTab('cockpit'),
    },
    {
      id: 'maps',
      label: lang === 'ar' ? 'خرائط جوجل' : 'Maps',
      active: activeTab === 'cockpit' && isMapFullscreen,
      activeRingClass: 'ring-2 ring-sky-400 bg-sky-500/15 dark:bg-sky-500/20',
      icon: <GoogleMapsIcon className="w-11 h-11 sm:w-12 sm:h-12 drop-shadow-sm" />,
      onClick: onOpenMapsFullscreen,
    },
    {
      id: 'android-auto',
      label: lang === 'ar' ? 'أندرويد أوتو' : 'Android Auto',
      active: false,
      featured: true,
      activeRingClass: 'ring-2 ring-sky-400',
      icon: <AndroidAutoIcon className="w-11 h-11 sm:w-12 sm:h-12 drop-shadow-sm" />,
      onClick: onOpenAndroidAuto,
    },
    {
      id: 'youtube',
      label: lang === 'ar' ? 'يوتيوب' : 'YouTube',
      active: activeTab === 'youtube',
      activeRingClass: 'ring-2 ring-red-500 bg-red-500/12 dark:bg-red-500/18',
      icon: <YouTubeIcon className="w-11 h-11 sm:w-12 sm:h-12 drop-shadow-sm" />,
      onClick: () => onSelectTab('youtube'),
    },
    {
      id: 'music',
      label:
        musicSource === 'ytmusic'
          ? 'YT Music'
          : lang === 'ar'
          ? 'الموسيقى'
          : 'Music',
      active: false,
      activeRingClass: 'ring-2 ring-emerald-400',
      icon:
        musicSource === 'ytmusic' ? (
          <YouTubeMusicIcon className="w-11 h-11 sm:w-12 sm:h-12 drop-shadow-sm" />
        ) : (
          <SpotifyIcon className="w-11 h-11 sm:w-12 sm:h-12 drop-shadow-sm" />
        ),
      onClick: onOpenMusicHub,
    },
    {
      id: 'apps',
      label: lang === 'ar' ? 'الهاتف' : 'Phone',
      active: activeTab === 'apps' || hasActiveCall,
      activeRingClass: 'ring-2 ring-emerald-400 bg-emerald-500/12 dark:bg-emerald-500/18',
      icon: <PhoneAppIcon className="w-11 h-11 sm:w-12 sm:h-12 drop-shadow-sm" />,
      onClick: () => onSelectTab('apps'),
    },
    {
      id: 'browser',
      label: lang === 'ar' ? 'المتصفح' : 'Browser',
      active: activeTab === 'browser',
      activeRingClass: 'ring-2 ring-sky-500 bg-sky-500/12 dark:bg-sky-500/18',
      icon: <ChromeIcon className="w-11 h-11 sm:w-12 sm:h-12 drop-shadow-sm" />,
      onClick: () => onSelectTab('browser'),
    },
    {
      id: 'settings',
      label: t.tabs.settings,
      active: activeTab === 'settings',
      activeRingClass: 'ring-2 ring-cyan-400 bg-slate-500/15 dark:bg-white/[0.12]',
      icon: <SettingsAppIcon className="w-11 h-11 sm:w-12 sm:h-12 drop-shadow-sm" />,
      onClick: () => onSelectTab('settings'),
    },
  ];

  return (
    <nav
      aria-label="CarPlay Bottom App Dock"
      className="w-full shrink-0 liquid-glass-bottom-dock border-t border-slate-300/70 dark:border-white/[0.12] select-none z-20"
    >
      <div className="w-full overflow-x-auto auto-scroll touch-pan-x snap-x snap-mandatory scroll-smooth px-3 sm:px-4 py-2">
        <div className="w-max min-w-full max-w-[1400px] mx-auto flex flex-nowrap items-stretch justify-between gap-2.5 sm:gap-3">
          {dockItems.map((item) => (
            <button
              key={item.id}
              type="button"
              onClick={item.onClick}
              title={item.label}
              aria-label={item.label}
              aria-current={item.active ? 'page' : undefined}
              className={`relative shrink-0 snap-start flex-1 min-w-[108px] sm:min-w-[120px] min-h-[78px] sm:min-h-[84px] rounded-2xl px-3.5 sm:px-4 pt-2.5 pb-2 flex flex-col items-center justify-center gap-1.5 transition-all duration-150 active:scale-95 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-cyan-400 cursor-pointer ${
                item.active
                  ? item.activeRingClass
                  : item.featured
                  ? 'bg-sky-500/12 dark:bg-cyan-500/12 border border-sky-500/35 dark:border-cyan-400/35 hover:bg-sky-500/20'
                  : 'bg-slate-200/45 dark:bg-white/[0.04] border border-transparent hover:bg-slate-200/80 dark:hover:bg-white/[0.09]'
              }`}
            >
              {item.active && (
                <span
                  aria-hidden="true"
                  className="absolute top-1 w-8 h-[3px] rounded-full bg-cyan-500 dark:bg-cyan-400"
                />
              )}
              <div className="shrink-0 flex items-center justify-center">{item.icon}</div>
              <span
                className={`text-xs sm:text-[13px] font-extrabold leading-[1.35] truncate max-w-full whitespace-nowrap ${
                  item.active
                    ? 'text-slate-950 dark:text-white'
                    : item.featured
                    ? 'text-sky-700 dark:text-cyan-300'
                    : 'text-slate-800 dark:text-slate-200'
                }`}
              >
                {item.label}
              </span>
            </button>
          ))}
        </div>
      </div>
    </nav>
  );
};
