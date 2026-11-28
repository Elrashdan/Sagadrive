import React, { useState } from 'react';
import { Disc3, ExternalLink, Music2, Play, Radio, X } from 'lucide-react';
import { AppLanguage, MusicSource } from '../../types/automotive';

interface MusicPlayerModalProps {
  open: boolean;
  lang: AppLanguage;
  activeSource: MusicSource;
  onSelectSource: (source: MusicSource) => void;
  onClose: () => void;
  onLaunchNativeIntent: (pkgName: string, label: string) => void;
}

interface MusicStation {
  id: string;
  source: 'spotify' | 'ytmusic';
  titleAr: string;
  titleEn: string;
  subtitleAr: string;
  subtitleEn: string;
  embedUrl: string;
  externalUrl: string;
}

const MUSIC_STATIONS: MusicStation[] = [
  {
    id: 'sp-drive',
    source: 'spotify',
    titleAr: 'قيادة ليلية · Spotify',
    titleEn: 'Night Rider · Spotify',
    subtitleAr: 'موسيقى إلكترونية وهادئة للطرق السريعة',
    subtitleEn: 'Smooth electronic & chill highway mix',
    embedUrl: 'https://open.spotify.com/embed/playlist/37i9dQZF1DX6GJXiuZRisr?utm_source=generator&theme=0',
    externalUrl: 'https://open.spotify.com/playlist/37i9dQZF1DX6GJXiuZRisr',
  },
  {
    id: 'sp-arabic',
    source: 'spotify',
    titleAr: 'أفضل الأغاني العربية · Spotify',
    titleEn: 'Top Arabic Hits · Spotify',
    subtitleAr: 'قائمة تشغيل عربية محدثة للسيارة',
    subtitleEn: 'Curated Arabic driving favorites',
    embedUrl: 'https://open.spotify.com/embed/playlist/37i9dQZF1DX49jUV2NfGku?utm_source=generator&theme=0',
    externalUrl: 'https://open.spotify.com/playlist/37i9dQZF1DX49jUV2NfGku',
  },
  {
    id: 'sp-chill',
    source: 'spotify',
    titleAr: 'تركيز وهدوء · Lofi Beats',
    titleEn: 'Lofi Beats · Spotify',
    subtitleAr: 'إيقاعات مريحة للزحام الصباحي',
    subtitleEn: 'Relaxed beats for city commutes',
    embedUrl: 'https://open.spotify.com/embed/playlist/37i9dQZF1DWWQRwui0ExPn?utm_source=generator&theme=0',
    externalUrl: 'https://open.spotify.com/playlist/37i9dQZF1DWWQRwui0ExPn',
  },
  {
    id: 'ytm-lofi',
    source: 'ytmusic',
    titleAr: 'راديو القيادة الليلية · YT Music',
    titleEn: 'Night Drive Mix · YT Music',
    subtitleAr: 'بث مستمر بجودة صوت عالية',
    subtitleEn: 'Continuous high-bitrate driving stream',
    embedUrl: 'https://www.youtube-nocookie.com/embed/jfKfPfyJRdk?rel=0&modestbranding=1',
    externalUrl: 'https://music.youtube.com/watch?v=jfKfPfyJRdk',
  },
  {
    id: 'ytm-synth',
    source: 'ytmusic',
    titleAr: 'طريق سريع Synthwave · YT Music',
    titleEn: 'Highway Synthwave · YT Music',
    subtitleAr: 'موسيقى حماسية للطرق المفتوحة',
    subtitleEn: 'Energetic open-road synthwave radio',
    embedUrl: 'https://www.youtube-nocookie.com/embed/4xDzrJKXOOY?rel=0&modestbranding=1',
    externalUrl: 'https://music.youtube.com/watch?v=4xDzrJKXOOY',
  },
  {
    id: 'ytm-jazz',
    source: 'ytmusic',
    titleAr: 'جاز هادئ · YT Music',
    titleEn: 'Smooth Jazz Drive · YT Music',
    subtitleAr: 'أجواء مريحة للقيادة اليومية',
    subtitleEn: 'Calm jazz ambiance for daily drives',
    embedUrl: 'https://www.youtube-nocookie.com/embed/Dx5qFachd3A?rel=0&modestbranding=1',
    externalUrl: 'https://music.youtube.com/watch?v=Dx5qFachd3A',
  },
];

export const MusicPlayerModal: React.FC<MusicPlayerModalProps> = ({
  open,
  lang,
  activeSource,
  onSelectSource,
  onClose,
  onLaunchNativeIntent,
}) => {
  const provider: 'spotify' | 'ytmusic' =
    activeSource === 'ytmusic' ? 'ytmusic' : 'spotify';

  const providerStations = MUSIC_STATIONS.filter((s) => s.source === provider);
  const [selectedStationId, setSelectedStationId] = useState<string>(providerStations[0].id);

  if (!open) return null;

  const activeStation =
    providerStations.find((s) => s.id === selectedStationId) ?? providerStations[0];

  const handleSwitchProvider = (next: 'spotify' | 'ytmusic') => {
    onSelectSource(next);
    const first = MUSIC_STATIONS.find((s) => s.source === next);
    if (first) setSelectedStationId(first.id);
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="music-hub-title"
      className="fixed inset-0 z-50 bg-black/75 backdrop-blur-sm flex items-center justify-center p-3 sm:p-5"
    >
      <div className="w-full max-w-4xl h-[86vh] rounded-3xl bg-white dark:bg-[#111826] border border-slate-300 dark:border-[#26344C] shadow-2xl flex flex-col overflow-hidden">
        {/* Top Bar */}
        <div className="px-4 py-3 border-b border-slate-200 dark:border-[#222E43] flex items-center justify-between gap-3 shrink-0">
          <div className="flex items-center gap-2.5">
            <Music2
              className={`w-5 h-5 shrink-0 ${
                provider === 'spotify' ? 'text-[#1DB954]' : 'text-[#FF0033]'
              }`}
            />
            <h2
              id="music-hub-title"
              className="text-base font-extrabold text-slate-900 dark:text-white"
            >
              {lang === 'ar' ? 'تطبيقات الموسيقى (Spotify و YouTube Music)' : 'Music Apps (Spotify & YouTube Music)'}
            </h2>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            {/* Provider Segmented Switcher */}
            <div className="flex items-center gap-1 p-1 rounded-xl bg-slate-100 dark:bg-[#0D131E] border border-slate-200 dark:border-[#243045]">
              <button
                type="button"
                onClick={() => handleSwitchProvider('spotify')}
                className={`min-h-[40px] px-3.5 rounded-lg text-xs font-extrabold cursor-pointer transition-colors whitespace-nowrap ${
                  provider === 'spotify'
                    ? 'bg-[#1DB954] text-slate-950'
                    : 'text-slate-600 dark:text-slate-300'
                }`}
              >
                Spotify
              </button>
              <button
                type="button"
                onClick={() => handleSwitchProvider('ytmusic')}
                className={`min-h-[40px] px-3.5 rounded-lg text-xs font-extrabold cursor-pointer transition-colors whitespace-nowrap ${
                  provider === 'ytmusic'
                    ? 'bg-[#FF0033] text-white'
                    : 'text-slate-600 dark:text-slate-300'
                }`}
              >
                YouTube Music
              </button>
            </div>

            <button
              type="button"
              onClick={onClose}
              aria-label="Close"
              className="min-h-[42px] min-w-[42px] rounded-xl bg-slate-100 dark:bg-[#1B2537] text-slate-700 dark:text-slate-200 flex items-center justify-center cursor-pointer"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
        </div>

        {/* Main Split: Playlists Rail + Embedded Player */}
        <div className="flex-1 min-h-0 flex flex-col md:flex-row overflow-hidden">
          <aside className="md:w-72 shrink-0 border-b md:border-b-0 md:border-e border-slate-200 dark:border-[#222E43] p-3 flex flex-col justify-between gap-3 overflow-y-auto auto-scroll">
            <div className="flex flex-col gap-2">
              <div className="text-xs font-extrabold text-slate-500 dark:text-slate-400 px-1">
                {lang === 'ar' ? 'قوائم القيادة الجاهزة' : 'Driving Playlists'}
              </div>
              {providerStations.map((st) => {
                const isSelected = st.id === activeStation.id;
                return (
                  <button
                    key={st.id}
                    type="button"
                    onClick={() => setSelectedStationId(st.id)}
                    className={`min-h-[64px] p-3 rounded-xl text-start flex items-center gap-3 cursor-pointer border transition-colors ${
                      isSelected
                        ? provider === 'spotify'
                          ? 'bg-[#1DB954]/15 border-[#1DB954] text-emerald-900 dark:text-emerald-200'
                          : 'bg-[#FF0033]/15 border-[#FF0033] text-red-900 dark:text-red-200'
                        : 'bg-slate-50 dark:bg-[#151D2C] border-slate-200 dark:border-[#243045] text-slate-800 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-[#1C273B]'
                    }`}
                  >
                    {provider === 'spotify' ? (
                      <Disc3 className="w-5 h-5 shrink-0 text-[#1DB954]" />
                    ) : (
                      <Radio className="w-5 h-5 shrink-0 text-[#FF0033]" />
                    )}
                    <div className="min-w-0">
                      <div className="text-sm font-extrabold truncate">
                        {lang === 'ar' ? st.titleAr : st.titleEn}
                      </div>
                      <div className="text-[11px] font-semibold text-slate-500 dark:text-slate-400 truncate mt-0.5">
                        {lang === 'ar' ? st.subtitleAr : st.subtitleEn}
                      </div>
                    </div>
                  </button>
                );
              })}
            </div>

            {/* Android Native App Launch Action */}
            <div className="flex flex-col gap-2 pt-2 border-t border-slate-200 dark:border-[#222E43]">
              <button
                type="button"
                onClick={() =>
                  onLaunchNativeIntent(
                    provider === 'spotify'
                      ? 'com.spotify.music'
                      : 'com.google.android.apps.youtube.music',
                    provider === 'spotify' ? 'Spotify' : 'YouTube Music'
                  )
                }
                className={`w-full min-h-[48px] px-4 rounded-xl font-extrabold text-xs flex items-center justify-center gap-2 cursor-pointer active:scale-95 ${
                  provider === 'spotify'
                    ? 'bg-[#1DB954] text-slate-950'
                    : 'bg-[#FF0033] text-white'
                }`}
              >
                <Play className="w-4 h-4 shrink-0" />
                <span>
                  {lang === 'ar'
                    ? `فتح تطبيق ${provider === 'spotify' ? 'Spotify' : 'YouTube Music'}`
                    : `Open ${provider === 'spotify' ? 'Spotify' : 'YouTube Music'} App`}
                </span>
              </button>

              <a
                href={activeStation.externalUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="w-full min-h-[42px] px-3 rounded-xl bg-slate-100 dark:bg-[#1A2436] text-slate-700 dark:text-slate-200 font-bold text-xs flex items-center justify-center gap-1.5"
              >
                <ExternalLink className="w-3.5 h-3.5" />
                <span>{lang === 'ar' ? 'فتح في نافذة خارجية' : 'Open Externally'}</span>
              </a>
            </div>
          </aside>

          {/* Embedded Spotify / YouTube Music Viewport */}
          <div className="flex-1 min-w-0 min-h-0 bg-[#0B0F17] p-3">
            <iframe
              key={activeStation.id}
              src={activeStation.embedUrl}
              title={activeStation.titleEn}
              className="w-full h-full rounded-2xl border-0 bg-[#121212]"
              allow="autoplay; clipboard-write; encrypted-media; fullscreen; picture-in-picture"
              loading="lazy"
            />
          </div>
        </div>
      </div>
    </div>
  );
};
