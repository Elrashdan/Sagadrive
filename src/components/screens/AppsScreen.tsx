import React, { useState } from 'react';
import { Delete, Phone, PhoneIncoming } from 'lucide-react';
import { AppLanguage, MusicSource, NavTab } from '../../types/automotive';
import { Dictionary } from '../../i18n/translations';
import {
  AndroidAutoIcon,
  ChromeIcon,
  FmRadioIcon,
  GoogleMapsIcon,
  GooglePlayStoreIcon,
  Obd2AppIcon,
  SettingsAppIcon,
  SpotifyIcon,
  WazeIcon,
  WhatsAppIcon,
  YouTubeIcon,
  YouTubeMusicIcon,
} from '../AppBrandIcons';

interface AppsScreenProps {
  lang: AppLanguage;
  t: Dictionary;
  onSelectTab: (tab: NavTab) => void;
  onOpenAndroidAuto: () => void;
  onOpenMusicApp: (source: MusicSource) => void;
  onPlaceCall: (name: string, number: string) => void;
  onSimulateIncomingCall: () => void;
  onShowToast: (message: string) => void;
}

interface FavoriteContact {
  id: string;
  nameAr: string;
  nameEn: string;
  number: string;
}

const FAVORITE_CONTACTS: FavoriteContact[] = [
  { id: 'c1', nameAr: 'المنزل', nameEn: 'Home', number: '+20 100 245 8810' },
  { id: 'c2', nameAr: 'أحمد طارق', nameEn: 'Ahmed Tarek', number: '+20 111 490 3321' },
  { id: 'c3', nameAr: 'صيانة بروتون', nameEn: 'Proton Service', number: '19842' },
];

export const AppsScreen: React.FC<AppsScreenProps> = ({
  lang,
  t,
  onSelectTab,
  onOpenAndroidAuto,
  onOpenMusicApp,
  onPlaceCall,
  onSimulateIncomingCall,
  onShowToast,
}) => {
  const [dialedNumber, setDialedNumber] = useState('');

  const installedApps = [
    {
      id: 'maps',
      nameAr: 'خرائط جوجل',
      nameEn: 'Google Maps',
      icon: <GoogleMapsIcon className="w-12 h-12" />,
      action: () => onSelectTab('cockpit'),
    },
    {
      id: 'waze',
      nameAr: 'ويز (Waze)',
      nameEn: 'Waze',
      icon: <WazeIcon className="w-12 h-12" />,
      action: () => onShowToast(lang === 'ar' ? 'جاري فتح Waze للملاحة...' : 'Launching Waze Navigation...'),
    },
    {
      id: 'spotify',
      nameAr: 'سبوتيفاي',
      nameEn: 'Spotify',
      icon: <SpotifyIcon className="w-12 h-12" />,
      action: () => onOpenMusicApp('spotify'),
    },
    {
      id: 'ytmusic',
      nameAr: 'يوتيوب ميوزك',
      nameEn: 'YT Music',
      icon: <YouTubeMusicIcon className="w-12 h-12" />,
      action: () => onOpenMusicApp('ytmusic'),
    },
    {
      id: 'youtube',
      nameAr: 'يوتيوب',
      nameEn: 'YouTube',
      icon: <YouTubeIcon className="w-12 h-12" />,
      action: () => onSelectTab('youtube'),
    },
    {
      id: 'android-auto',
      nameAr: 'Android Auto',
      nameEn: 'Android Auto',
      icon: <AndroidAutoIcon className="w-12 h-12" />,
      action: onOpenAndroidAuto,
    },
    {
      id: 'play-store',
      nameAr: 'متجر جوجل',
      nameEn: 'Play Store',
      icon: <GooglePlayStoreIcon className="w-12 h-12" />,
      action: () =>
        onShowToast(
          lang === 'ar'
            ? 'جاري فتح متجر Google Play (com.android.vending)'
            : 'Launching Google Play Store (com.android.vending)'
        ),
    },
    {
      id: 'whatsapp',
      nameAr: 'واتساب',
      nameEn: 'WhatsApp',
      icon: <WhatsAppIcon className="w-12 h-12" />,
      action: () => onShowToast(lang === 'ar' ? 'واتساب يعمل بوضع القيادة الصوتي' : 'WhatsApp voice-drive mode ready'),
    },
    {
      id: 'obd',
      nameAr: 'فحص OBD2',
      nameEn: 'OBD2 Scanner',
      icon: <Obd2AppIcon className="w-12 h-12" />,
      action: () => onSelectTab('settings'),
    },
    {
      id: 'radio',
      nameAr: 'راديو FM',
      nameEn: 'FM Radio',
      icon: <FmRadioIcon className="w-12 h-12" />,
      action: () => onShowToast(lang === 'ar' ? 'FM 100.6 · نجوم إف إم' : 'FM 100.6 · Nogoum FM tuned'),
    },
    {
      id: 'browser',
      nameAr: 'المتصفح',
      nameEn: 'Chrome',
      icon: <ChromeIcon className="w-12 h-12" />,
      action: () => onSelectTab('browser'),
    },
    {
      id: 'settings',
      nameAr: 'الإعدادات',
      nameEn: 'Settings',
      icon: <SettingsAppIcon className="w-12 h-12" />,
      action: () => onSelectTab('settings'),
    },
  ];

  const handleDialKey = (digit: string) => {
    setDialedNumber((prev) => (prev.length < 15 ? prev + digit : prev));
  };

  const handleCallDialed = () => {
    if (!dialedNumber.trim()) return;
    onPlaceCall(dialedNumber, dialedNumber);
    setDialedNumber('');
  };

  return (
    <div className="h-full w-full flex flex-col md:flex-row gap-3.5 overflow-hidden">
      {/* Start Panel (63%): Real-Icon Liquid Glass App Launcher Grid */}
      <section className="flex-[63] min-h-0 rounded-[28px] liquid-glass p-5 flex flex-col gap-4 overflow-y-auto auto-scroll">
        <div className="flex items-center justify-between gap-2">
          <h2 className="text-lg font-extrabold text-slate-900 dark:text-white">
            {t.apps.installedApps}
          </h2>
          <button
            type="button"
            onClick={onSimulateIncomingCall}
            className="min-h-[42px] px-4 rounded-full bg-emerald-500/15 hover:bg-emerald-500/25 text-emerald-700 dark:text-emerald-300 text-xs font-extrabold flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
          >
            <PhoneIncoming className="w-4 h-4" />
            <span>{t.call.simulateCall}</span>
          </button>
        </div>

        <div className="grid grid-cols-3 sm:grid-cols-4 gap-3.5">
          {installedApps.map((app) => (
            <button
              key={app.id}
              type="button"
              onClick={app.action}
              className="p-2.5 rounded-3xl hover:bg-white/30 dark:hover:bg-white/[0.06] flex flex-col items-center justify-center gap-2 transition-all active:scale-92 cursor-pointer group"
            >
              <div className="w-16 h-16 rounded-[20px] liquid-glass-tile flex items-center justify-center transition-transform group-hover:scale-105">
                {app.icon}
              </div>
              <span className="text-xs sm:text-sm font-extrabold text-slate-900 dark:text-white text-center leading-tight truncate max-w-full">
                {lang === 'ar' ? app.nameAr : app.nameEn}
              </span>
            </button>
          ))}
        </div>
      </section>

      {/* End Panel (37%): Quick Phone Dialer & Favorites */}
      <section className="flex-[37] min-h-0 rounded-[28px] liquid-glass p-4 flex flex-col justify-between gap-2.5 overflow-y-auto auto-scroll">
        <div>
          <h2 className="text-base font-extrabold text-slate-900 dark:text-white mb-2.5">
            {t.apps.quickPhone}
          </h2>

          {/* Favorites Row */}
          <div className="grid grid-cols-3 gap-2 mb-3">
            {FAVORITE_CONTACTS.map((contact) => (
              <button
                key={contact.id}
                type="button"
                onClick={() =>
                  onPlaceCall(lang === 'ar' ? contact.nameAr : contact.nameEn, contact.number)
                }
                className="min-h-[52px] px-2 py-2 rounded-2xl bg-slate-50 dark:bg-[#1E2330] hover:bg-emerald-500/15 flex flex-col items-center justify-center gap-0.5 cursor-pointer active:scale-95"
              >
                <span className="text-xs font-extrabold text-slate-900 dark:text-white truncate max-w-full">
                  {lang === 'ar' ? contact.nameAr : contact.nameEn}
                </span>
                <span className="text-[10px] font-bold text-emerald-600 dark:text-emerald-400">
                  {t.call.callNow}
                </span>
              </button>
            ))}
          </div>

          {/* Dialed Number Display */}
          <div className="h-[46px] px-3.5 rounded-2xl bg-slate-100 dark:bg-[#0D1018] flex items-center justify-between gap-2 mb-2.5">
            <span
              dir="ltr"
              className="font-telemetry text-lg font-extrabold text-slate-900 dark:text-white truncate"
            >
              {dialedNumber || '---'}
            </span>
            {dialedNumber && (
              <button
                type="button"
                onClick={() => setDialedNumber((n) => n.slice(0, -1))}
                className="p-2 text-slate-500 hover:text-red-500 cursor-pointer"
                aria-label="Backspace"
              >
                <Delete className="w-5 h-5" />
              </button>
            )}
          </div>

          {/* Automotive Large Touch Keypad */}
          <div className="grid grid-cols-3 gap-1.5" dir="ltr">
            {['1', '2', '3', '4', '5', '6', '7', '8', '9', '*', '0', '#'].map((key) => (
              <button
                key={key}
                type="button"
                onClick={() => handleDialKey(key)}
                className="min-h-[44px] rounded-2xl bg-slate-100 dark:bg-[#1E2330] hover:bg-slate-200 dark:hover:bg-[#272E3F] font-telemetry text-lg font-extrabold text-slate-900 dark:text-white active:scale-95 transition-transform cursor-pointer"
              >
                {key}
              </button>
            ))}
          </div>
        </div>

        {/* Large Call Action */}
        <button
          type="button"
          onClick={handleCallDialed}
          disabled={!dialedNumber.trim()}
          className="w-full min-h-[48px] rounded-2xl bg-emerald-500 hover:bg-emerald-400 disabled:opacity-45 text-slate-950 font-extrabold text-base flex items-center justify-center gap-2 cursor-pointer active:scale-[0.98]"
        >
          <Phone className="w-5 h-5" />
          <span>{t.call.callNow}</span>
        </button>
      </section>
    </div>
  );
};
