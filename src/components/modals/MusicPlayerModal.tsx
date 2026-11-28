import React, { useState } from 'react';
import {
  Disc3,
  ExternalLink,
  Mic,
  MicOff,
  Music2,
  Pause,
  Play,
  Radio,
  Search,
  SkipBack,
  SkipForward,
  Smartphone,
  X,
} from 'lucide-react';
import { AppLanguage, MusicSource } from '../../types/automotive';
import { useVoiceSearch } from '../../hooks/useVoiceSearch';

interface MusicPlayerModalProps {
  open: boolean;
  lang: AppLanguage;
  activeSource: MusicSource;
  isPlaying: boolean;
  onSelectSource: (source: MusicSource) => void;
  onPlayPause: () => void;
  onPrevTrack: () => void;
  onNextTrack: () => void;
  onClose: () => void;
  onLaunchNativeIntent: (pkgName: string, label: string) => void;
  onShowToast?: (msg: string) => void;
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
    embedUrl:
      'https://open.spotify.com/embed/playlist/37i9dQZF1DX6GJXiuZRisr?utm_source=generator&theme=0',
    externalUrl: 'https://open.spotify.com/playlist/37i9dQZF1DX6GJXiuZRisr',
  },
  {
    id: 'sp-arabic',
    source: 'spotify',
    titleAr: 'أفضل الأغاني العربية · Spotify',
    titleEn: 'Top Arabic Hits · Spotify',
    subtitleAr: 'قائمة تشغيل عربية محدثة للسيارة',
    subtitleEn: 'Curated Arabic driving favorites',
    embedUrl:
      'https://open.spotify.com/embed/playlist/37i9dQZF1DX49jUV2NfGku?utm_source=generator&theme=0',
    externalUrl: 'https://open.spotify.com/playlist/37i9dQZF1DX49jUV2NfGku',
  },
  {
    id: 'sp-chill',
    source: 'spotify',
    titleAr: 'تركيز وهدوء · Lofi Beats',
    titleEn: 'Lofi Beats · Spotify',
    subtitleAr: 'إيقاعات مريحة للزحام الصباحي',
    subtitleEn: 'Relaxed beats for city commutes',
    embedUrl:
      'https://open.spotify.com/embed/playlist/37i9dQZF1DWWQRwui0ExPn?utm_source=generator&theme=0',
    externalUrl: 'https://open.spotify.com/playlist/37i9dQZF1DWWQRwui0ExPn',
  },
  {
    id: 'ytm-lofi',
    source: 'ytmusic',
    titleAr: 'راديو القيادة الليلية · YT Music',
    titleEn: 'Night Drive Mix · YT Music',
    subtitleAr: 'بث مستمر بجودة صوت عالية',
    subtitleEn: 'Continuous high-bitrate driving stream',
    embedUrl: 'https://www.youtube.com/embed/lTRiuFIWV54?rel=0&playsinline=1',
    externalUrl: 'https://music.youtube.com/watch?v=lTRiuFIWV54',
  },
  {
    id: 'ytm-synth',
    source: 'ytmusic',
    titleAr: 'طريق سريع Synthwave · YT Music',
    titleEn: 'Highway Synthwave · YT Music',
    subtitleAr: 'موسيقى حماسية للطرق المفتوحة',
    subtitleEn: 'Energetic open-road synthwave radio',
    embedUrl: 'https://www.youtube.com/embed/4xDzrJKXOOY?rel=0&playsinline=1',
    externalUrl: 'https://music.youtube.com/watch?v=4xDzrJKXOOY',
  },
  {
    id: 'ytm-jazz',
    source: 'ytmusic',
    titleAr: 'جاز هادئ · YT Music',
    titleEn: 'Smooth Jazz Drive · YT Music',
    subtitleAr: 'أجواء مريحة للقيادة اليومية',
    subtitleEn: 'Calm jazz ambiance for daily drives',
    embedUrl: 'https://www.youtube.com/embed/Dx5qFachd3A?rel=0&playsinline=1',
    externalUrl: 'https://music.youtube.com/watch?v=Dx5qFachd3A',
  },
];

export const MusicPlayerModal: React.FC<MusicPlayerModalProps> = ({
  open,
  lang,
  activeSource,
  isPlaying,
  onSelectSource,
  onPlayPause,
  onPrevTrack,
  onNextTrack,
  onClose,
  onLaunchNativeIntent,
  onShowToast,
}) => {
  const provider: 'spotify' | 'ytmusic' =
    activeSource === 'ytmusic' ? 'ytmusic' : 'spotify';

  const providerStations = MUSIC_STATIONS.filter((s) => s.source === provider);
  const [selectedStationId, setSelectedStationId] = useState<string>(providerStations[0].id);
  const [searchQuery, setSearchQuery] = useState('');

  const { isListening, startListening } = useVoiceSearch({
    lang,
    onTranscript: (spoken) => {
      setSearchQuery(spoken);
    },
    onError: onShowToast,
  });

  if (!open) return null;

  const activeStation =
    providerStations.find((s) => s.id === selectedStationId) ?? providerStations[0];

  const handleSwitchProvider = (next: 'spotify' | 'ytmusic') => {
    onSelectSource(next);
    const first = MUSIC_STATIONS.find((s) => s.source === next);
    if (first) setSelectedStationId(first.id);
  };

  const trimmedQuery = searchQuery.trim();
  const realSearchUrl =
    provider === 'spotify'
      ? `https://open.spotify.com/search/${encodeURIComponent(trimmedQuery)}`
      : `https://music.youtube.com/search?q=${encodeURIComponent(trimmedQuery)}`;

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="music-hub-title"
      className="fixed inset-0 z-50 bg-black/75 backdrop-blur-sm flex items-center justify-center p-3 sm:p-5"
    >
      <div className="w-full max-w-4xl h-[88vh] rounded-3xl bg-white dark:bg-[#111826] border border-slate-300 dark:border-[#26344C] shadow-2xl flex flex-col overflow-hidden">
        {/* Top Bar */}
        <div className="px-4 py-3 border-b border-slate-200 dark:border-[#222E43] flex items-center justify-between gap-3 shrink-0">
          <div className="flex items-center gap-2.5 min-w-0">
            <Music2
              className={`w-5 h-5 shrink-0 ${
                provider === 'spotify' ? 'text-[#1DB954]' : 'text-[#FF0033]'
              }`}
            />
            <h2
              id="music-hub-title"
              className="text-sm sm:text-base font-extrabold text-slate-900 dark:text-white truncate"
            >
              {lang === 'ar'
                ? 'الموسيقى والتحكم المباشر بالهاتف'
                : 'Music & Live Phone Media Control'}
            </h2>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            {/* Provider Segmented Switcher */}
            <div className="flex items-center gap-1 p-1 rounded-xl bg-slate-100 dark:bg-[#0D131E] border border-slate-200 dark:border-[#243045]">
              <button
                type="button"
                onClick={() => handleSwitchProvider('spotify')}
                className={`min-h-[38px] px-3.5 rounded-lg text-xs font-extrabold cursor-pointer transition-colors whitespace-nowrap ${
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
                className={`min-h-[38px] px-3.5 rounded-lg text-xs font-extrabold cursor-pointer transition-colors whitespace-nowrap ${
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

        {/* Voice Search Bar for Real Spotify / YouTube Music App */}
        <div className="px-4 py-2.5 border-b border-slate-200 dark:border-[#222E43] bg-slate-50/80 dark:bg-[#0D1420] flex flex-wrap items-center gap-2 shrink-0">
          <div className="relative flex-1 min-w-[200px]">
            <Search className="w-4 h-4 text-slate-400 absolute top-1/2 -translate-y-1/2 start-3.5 pointer-events-none" />
            <input
              type="text"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder={
                isListening
                  ? lang === 'ar'
                    ? 'تحدث الآن باسم الأغنية أو المطرب...'
                    : 'Listening for song or artist...'
                  : lang === 'ar'
                  ? `ابحث بالصوت أو الكتابة في ${provider === 'spotify' ? 'Spotify' : 'YouTube Music'}...`
                  : `Search by voice or text in ${provider === 'spotify' ? 'Spotify' : 'YouTube Music'}...`
              }
              className="w-full h-[46px] ps-10 pe-3 rounded-xl bg-white dark:bg-[#131C2D] border border-slate-300 dark:border-[#29364E] text-sm font-semibold text-slate-900 dark:text-white placeholder:text-slate-400 focus:outline-none focus:border-cyan-500"
            />
          </div>

          <button
            type="button"
            onClick={startListening}
            title={lang === 'ar' ? 'بحث صوتي عن أغنية' : 'Voice search music'}
            aria-label={lang === 'ar' ? 'بحث صوتي عن أغنية' : 'Voice search music'}
            className={`min-h-[46px] px-3.5 rounded-xl font-extrabold text-xs flex items-center gap-1.5 cursor-pointer active:scale-95 ${
              isListening
                ? 'bg-red-600 text-white animate-pulse'
                : 'bg-cyan-500/15 dark:bg-cyan-400/20 text-sky-700 dark:text-cyan-300 border border-cyan-500/35'
            }`}
          >
            {isListening ? <MicOff className="w-4 h-4" /> : <Mic className="w-4 h-4" />}
            <span>{lang === 'ar' ? 'بحث صوتي' : 'Voice'}</span>
          </button>

          {trimmedQuery && (
            <a
              href={realSearchUrl}
              target="_blank"
              rel="noopener noreferrer"
              className={`min-h-[46px] px-4 rounded-xl font-extrabold text-xs flex items-center gap-1.5 shadow-sm ${
                provider === 'spotify'
                  ? 'bg-[#1DB954] text-slate-950'
                  : 'bg-[#FF0033] text-white'
              }`}
            >
              <ExternalLink className="w-4 h-4 shrink-0" />
              <span>
                {lang === 'ar'
                  ? `بحث «${trimmedQuery}» في ${provider === 'spotify' ? 'Spotify' : 'YT Music'}`
                  : `Search "${trimmedQuery}"`}
              </span>
            </a>
          )}
        </div>

        {/* Main Split: Playlists + Direct Phone Remote Controls + Embedded Player */}
        <div className="flex-1 min-h-0 flex flex-col md:flex-row overflow-hidden">
          <aside className="md:w-72 shrink-0 border-b md:border-b-0 md:border-e border-slate-200 dark:border-[#222E43] p-3 flex flex-col justify-between gap-3 overflow-y-auto auto-scroll">
            <div className="flex flex-col gap-2">
              {/* Direct Phone Media Remote Bridge (AVRCP / Android Media Keys) */}
              <div className="rounded-2xl bg-slate-100 dark:bg-[#151E2E] border border-slate-200 dark:border-[#26344C] p-3">
                <div className="text-[11px] font-extrabold text-sky-700 dark:text-cyan-300 mb-2 flex items-center gap-1.5">
                  <Smartphone className="w-3.5 h-3.5 shrink-0" />
                  <span>
                    {lang === 'ar'
                      ? 'تحكم مباشر بمشغّل الهاتف النشط'
                      : 'Active Phone Media Remote'}
                  </span>
                </div>
                <div className="flex items-center justify-between gap-2">
                  <button
                    type="button"
                    onClick={onPrevTrack}
                    aria-label="Previous track"
                    className="flex-1 h-11 rounded-xl bg-white dark:bg-[#0E1523] text-slate-900 dark:text-white flex items-center justify-center cursor-pointer active:scale-95 border border-slate-200 dark:border-white/10"
                  >
                    <SkipBack className="w-5 h-5" />
                  </button>
                  <button
                    type="button"
                    onClick={onPlayPause}
                    aria-label="Play or Pause"
                    className={`flex-1 h-11 rounded-xl flex items-center justify-center cursor-pointer active:scale-95 ${
                      provider === 'spotify'
                        ? 'bg-[#1DB954] text-slate-950'
                        : 'bg-[#FF0033] text-white'
                    }`}
                  >
                    {isPlaying ? <Pause className="w-5 h-5" /> : <Play className="w-5 h-5" />}
                  </button>
                  <button
                    type="button"
                    onClick={onNextTrack}
                    aria-label="Next track"
                    className="flex-1 h-11 rounded-xl bg-white dark:bg-[#0E1523] text-slate-900 dark:text-white flex items-center justify-center cursor-pointer active:scale-95 border border-slate-200 dark:border-white/10"
                  >
                    <SkipForward className="w-5 h-5" />
                  </button>
                </div>
              </div>

              <div className="text-xs font-extrabold text-slate-500 dark:text-slate-400 px-1 pt-1">
                {lang === 'ar' ? 'قوائم القيادة الجاهزة' : 'Driving Playlists'}
              </div>
              {providerStations.map((st) => {
                const isSelected = st.id === activeStation.id;
                return (
                  <button
                    key={st.id}
                    type="button"
                    onClick={() => setSelectedStationId(st.id)}
                    className={`min-h-[60px] p-2.5 rounded-xl text-start flex items-center gap-2.5 cursor-pointer border transition-colors ${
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
                      <div className="text-xs sm:text-sm font-extrabold truncate">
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
                className={`w-full min-h-[46px] px-4 rounded-xl font-extrabold text-xs flex items-center justify-center gap-2 cursor-pointer active:scale-95 ${
                  provider === 'spotify'
                    ? 'bg-[#1DB954] text-slate-950'
                    : 'bg-[#FF0033] text-white'
                }`}
              >
                <Smartphone className="w-4 h-4 shrink-0" />
                <span>
                  {lang === 'ar'
                    ? `فتح تطبيق ${provider === 'spotify' ? 'Spotify' : 'YouTube Music'} الحقيقي`
                    : `Launch Real ${provider === 'spotify' ? 'Spotify' : 'YouTube Music'}`}
                </span>
              </button>

              <a
                href={activeStation.externalUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="w-full min-h-[40px] px-3 rounded-xl bg-slate-100 dark:bg-[#1A2436] text-slate-700 dark:text-slate-200 font-bold text-xs flex items-center justify-center gap-1.5"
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
              referrerPolicy="strict-origin-when-cross-origin"
              allow="autoplay; clipboard-write; encrypted-media; fullscreen; picture-in-picture"
              loading="lazy"
            />
          </div>
        </div>
      </div>
    </div>
  );
};
