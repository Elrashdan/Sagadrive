import React, { useRef, useState } from 'react';
import {
  ArrowLeft,
  ArrowRight,
  ExternalLink,
  Home,
  Maximize2,
  Mic,
  MicOff,
  PlayCircle,
  RotateCw,
  Search,
  Smartphone,
} from 'lucide-react';
import { AppLanguage } from '../../types/automotive';
import { Dictionary } from '../../i18n/translations';
import { useVoiceSearch } from '../../hooks/useVoiceSearch';

interface YouTubeScreenProps {
  lang: AppLanguage;
  t: Dictionary;
  onLaunchNativeYouTube?: () => void;
  onShowToast?: (msg: string) => void;
}

interface QuickVideo {
  id: string;
  videoId: string;
  titleAr: string;
  titleEn: string;
  channel: string;
}

const QUICK_VIDEOS: QuickVideo[] = [
  {
    id: 'lofi',
    videoId: 'lTRiuFIWV54',
    titleAr: 'موسيقى هادئة للقيادة الليلية',
    titleEn: 'Night Drive Lofi Session',
    channel: 'Lofi Girl · Mix',
  },
  {
    id: 'quran',
    videoId: 'rT5FnEblOPE',
    titleAr: 'سورة الكهف · مشاري العفاسي',
    titleEn: 'Surah Al-Kahf · Mishary Alafasy',
    channel: 'Quran Recitation',
  },
  {
    id: 'drive',
    videoId: '4xDzrJKXOOY',
    titleAr: 'موسيقى Synthwave للطرق السريعة',
    titleEn: 'Highway Synthwave Radio',
    channel: 'Lofi Girl · Synthwave',
  },
  {
    id: 'jazz',
    videoId: 'Dx5qFachd3A',
    titleAr: 'موسيقى جاز راقية للقيادة',
    titleEn: 'Smooth Driving Jazz',
    channel: 'Cafe Music BGM',
  },
];

function extractYouTubeId(input: string): string | null {
  const trimmed = input.trim();
  const patterns = [
    /(?:youtube\.com\/(?:watch\?v=|embed\/|shorts\/|live\/)|youtu\.be\/)([a-zA-Z0-9_-]{11})/,
    /[?&]v=([a-zA-Z0-9_-]{11})/,
    /^([a-zA-Z0-9_-]{11})$/,
  ];
  for (const regex of patterns) {
    const match = trimmed.match(regex);
    if (match) return match[1];
  }
  return null;
}

export const YouTubeScreen: React.FC<YouTubeScreenProps> = ({
  lang,
  t,
  onLaunchNativeYouTube,
  onShowToast,
}) => {
  const [history, setHistory] = useState<string[]>([QUICK_VIDEOS[0].videoId]);
  const [historyIndex, setHistoryIndex] = useState(0);
  const [searchInput, setSearchInput] = useState('');
  const [pendingSearchQuery, setPendingSearchQuery] = useState<string | null>(null);
  const [reloadKey, setReloadKey] = useState(0);
  const playerContainerRef = useRef<HTMLDivElement | null>(null);

  const currentVideoId = history[historyIndex];
  const embedUrl = `https://www.youtube.com/embed/${currentVideoId}?rel=0&playsinline=1`;
  const externalUrl = pendingSearchQuery
    ? `https://m.youtube.com/results?search_query=${encodeURIComponent(pendingSearchQuery)}`
    : `https://m.youtube.com/watch?v=${currentVideoId}`;

  const navigateToVideo = (videoId: string) => {
    const nextHistory = history.slice(0, historyIndex + 1);
    nextHistory.push(videoId);
    setHistory(nextHistory);
    setHistoryIndex(nextHistory.length - 1);
  };

  const applySearch = (rawQuery: string) => {
    const trimmed = rawQuery.trim();
    if (!trimmed) return;

    const extracted = extractYouTubeId(trimmed);
    if (extracted) {
      navigateToVideo(extracted);
      setPendingSearchQuery(null);
      setSearchInput('');
      return;
    }

    const q = trimmed.toLowerCase();
    const found = QUICK_VIDEOS.find(
      (v) =>
        v.titleAr.toLowerCase().includes(q) ||
        v.titleEn.toLowerCase().includes(q) ||
        v.channel.toLowerCase().includes(q)
    );
    if (found) {
      navigateToVideo(found.videoId);
    }
    setPendingSearchQuery(trimmed);
  };

  const { isListening, startListening } = useVoiceSearch({
    lang,
    onTranscript: (spoken) => {
      setSearchInput(spoken);
      applySearch(spoken);
    },
    onError: onShowToast,
  });

  const handleBack = () => {
    if (historyIndex > 0) {
      setHistoryIndex(historyIndex - 1);
    }
  };

  const handleHome = () => {
    setPendingSearchQuery(null);
    navigateToVideo(QUICK_VIDEOS[0].videoId);
  };

  const handleReload = () => {
    setReloadKey((k) => k + 1);
  };

  const handleFullscreen = () => {
    const el = playerContainerRef.current;
    if (!el) return;
    if (document.fullscreenElement) {
      void document.exitFullscreen();
    } else if (el.requestFullscreen) {
      void el.requestFullscreen();
    }
  };

  const handleSearchSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    applySearch(searchInput);
  };

  const BackIcon = lang === 'ar' ? ArrowRight : ArrowLeft;

  return (
    <div className="h-full w-full flex flex-col gap-2.5 overflow-hidden">
      {/* Large Driver-Friendly YouTube Toolbar with Voice Search */}
      <div className="shrink-0 flex items-center justify-between gap-2 bg-white dark:bg-[#151B26] border border-slate-300 dark:border-[#243045] rounded-2xl p-2">
        <div className="flex items-center gap-2 shrink-0">
          <button
            type="button"
            onClick={handleBack}
            disabled={historyIndex === 0}
            className="min-h-[46px] px-3.5 rounded-xl bg-slate-100 dark:bg-[#1C2536] disabled:opacity-40 hover:bg-slate-200 dark:hover:bg-[#253147] text-slate-900 dark:text-white font-bold text-sm flex items-center gap-1.5 cursor-pointer transition-transform active:scale-95 whitespace-nowrap"
          >
            <BackIcon className="w-5 h-5" />
            <span className="hidden md:inline">{t.youtube.back}</span>
          </button>

          <button
            type="button"
            onClick={handleHome}
            className="min-h-[46px] px-3.5 rounded-xl bg-slate-100 dark:bg-[#1C2536] hover:bg-slate-200 dark:hover:bg-[#253147] text-slate-900 dark:text-white font-bold text-sm flex items-center gap-1.5 cursor-pointer transition-transform active:scale-95 whitespace-nowrap"
          >
            <Home className="w-5 h-5 text-red-500" />
            <span className="hidden md:inline">{t.youtube.home}</span>
          </button>

          <button
            type="button"
            onClick={handleReload}
            className="min-h-[46px] px-3 rounded-xl bg-slate-100 dark:bg-[#1C2536] hover:bg-slate-200 dark:hover:bg-[#253147] text-slate-900 dark:text-white font-bold text-sm flex items-center gap-1.5 cursor-pointer transition-transform active:scale-95 whitespace-nowrap"
          >
            <RotateCw className="w-4 h-4" />
          </button>
        </div>

        {/* Search / Video URL Bar + Voice Mic */}
        <form onSubmit={handleSearchSubmit} className="flex-1 flex items-center gap-2 min-w-0">
          <div className="relative flex-1 min-w-0">
            <Search className="w-4 h-4 text-slate-400 absolute top-1/2 -translate-y-1/2 start-3.5 pointer-events-none" />
            <input
              type="text"
              value={searchInput}
              onChange={(e) => setSearchInput(e.target.value)}
              placeholder={
                isListening
                  ? lang === 'ar'
                    ? 'تحدث الآن للبحث في يوتيوب...'
                    : 'Listening for YouTube search...'
                  : t.youtube.searchPlaceholder
              }
              className="w-full h-[46px] ps-10 pe-3 rounded-xl bg-slate-100 dark:bg-[#0E141F] border border-slate-300 dark:border-[#29364E] text-sm font-semibold text-slate-900 dark:text-white placeholder:text-slate-400 focus:outline-none focus:border-red-500"
            />
          </div>

          <button
            type="button"
            onClick={startListening}
            title={lang === 'ar' ? 'بحث صوتي في يوتيوب' : 'Voice search YouTube'}
            aria-label={lang === 'ar' ? 'بحث صوتي في يوتيوب' : 'Voice search YouTube'}
            className={`min-h-[46px] min-w-[46px] px-3 rounded-xl font-bold text-sm flex items-center justify-center gap-1.5 cursor-pointer transition-all active:scale-95 shrink-0 ${
              isListening
                ? 'bg-red-600 text-white animate-pulse shadow-lg shadow-red-600/40'
                : 'bg-cyan-500/15 dark:bg-cyan-400/20 text-sky-700 dark:text-cyan-300 border border-cyan-500/35'
            }`}
          >
            {isListening ? <MicOff className="w-5 h-5" /> : <Mic className="w-5 h-5" />}
          </button>

          <button
            type="submit"
            className="min-h-[46px] px-3.5 rounded-xl bg-slate-900 dark:bg-white text-white dark:text-slate-950 font-extrabold text-xs sm:text-sm flex items-center gap-1.5 cursor-pointer active:scale-95 shrink-0 whitespace-nowrap"
          >
            <Search className="w-4 h-4" />
            <span className="hidden sm:inline">{lang === 'ar' ? 'بحث' : 'Search'}</span>
          </button>

          <button
            type="button"
            onClick={handleFullscreen}
            className="min-h-[46px] px-3.5 rounded-xl bg-red-600 hover:bg-red-500 text-white font-bold text-sm flex items-center gap-1.5 cursor-pointer transition-transform active:scale-95 shrink-0 whitespace-nowrap"
          >
            <Maximize2 className="w-4 h-4" />
            <span className="hidden lg:inline">{t.youtube.fullscreen}</span>
          </button>
        </form>
      </div>

      {/* Real YouTube Search Handoff Strip when user searched by voice/text */}
      {pendingSearchQuery && (
        <div className="shrink-0 rounded-2xl bg-red-50 dark:bg-red-950/35 border border-red-300 dark:border-red-500/40 px-4 py-2.5 flex flex-wrap items-center justify-between gap-2">
          <div className="text-xs sm:text-sm font-extrabold text-red-900 dark:text-red-200 truncate">
            {lang === 'ar'
              ? `نتائج البحث عن «${pendingSearchQuery}» في تطبيق يوتيوب الحقيقي:`
              : `Open real YouTube search for "${pendingSearchQuery}":`}
          </div>
          <div className="flex items-center gap-2 shrink-0">
            <a
              href={`https://m.youtube.com/results?search_query=${encodeURIComponent(pendingSearchQuery)}`}
              target="_blank"
              rel="noopener noreferrer"
              className="min-h-[40px] px-4 rounded-xl bg-red-600 hover:bg-red-500 text-white text-xs font-extrabold flex items-center gap-1.5"
            >
              <ExternalLink className="w-4 h-4" />
              <span>{lang === 'ar' ? 'فتح البحث في YouTube' : 'Open YouTube Results'}</span>
            </a>
            {onLaunchNativeYouTube && (
              <button
                type="button"
                onClick={onLaunchNativeYouTube}
                className="min-h-[40px] px-3.5 rounded-xl bg-slate-900 dark:bg-white text-white dark:text-slate-950 text-xs font-extrabold flex items-center gap-1.5 cursor-pointer"
              >
                <Smartphone className="w-4 h-4" />
                <span>{lang === 'ar' ? 'تطبيق الهاتف' : 'Phone App'}</span>
              </button>
            )}
          </div>
        </div>
      )}

      {/* Main Split: Full-Area Video Player + Driver Quick Picks Sidebar */}
      <div className="flex-1 min-h-0 flex gap-2.5 overflow-hidden">
        <div
          ref={playerContainerRef}
          className="flex-[70] min-w-0 h-full rounded-2xl overflow-hidden bg-black border border-slate-300 dark:border-[#243045] relative"
        >
          <iframe
            key={`${currentVideoId}-${reloadKey}`}
            src={embedUrl}
            title="YouTube Automotive Player"
            className="w-full h-full border-0"
            referrerPolicy="strict-origin-when-cross-origin"
            allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share; fullscreen"
            allowFullScreen
          />
        </div>

        {/* Quick Picks Rail + Direct Phone App Launcher */}
        <aside className="flex-[30] min-w-[215px] h-full rounded-2xl bg-white dark:bg-[#151B26] border border-slate-300 dark:border-[#243045] p-3 flex flex-col justify-between gap-2 overflow-y-auto auto-scroll">
          <div className="flex flex-col gap-2">
            <div className="text-xs font-extrabold text-slate-500 dark:text-slate-400 px-1">
              {t.youtube.quickPicks}
            </div>
            {QUICK_VIDEOS.map((vid) => {
              const active = vid.videoId === currentVideoId;
              return (
                <button
                  key={vid.id}
                  type="button"
                  onClick={() => navigateToVideo(vid.videoId)}
                  className={`w-full min-h-[60px] p-2.5 rounded-xl text-start flex items-center gap-2.5 transition-all cursor-pointer border ${
                    active
                      ? 'bg-red-50 dark:bg-red-500/15 border-red-400 dark:border-red-500/50 text-red-700 dark:text-red-300'
                      : 'bg-slate-50 dark:bg-[#101621] hover:bg-slate-100 dark:hover:bg-[#1A2334] border-slate-200 dark:border-[#232F44] text-slate-900 dark:text-white'
                  }`}
                >
                  <PlayCircle
                    className={`w-6 h-6 shrink-0 ${
                      active ? 'text-red-500' : 'text-slate-400 dark:text-slate-500'
                    }`}
                  />
                  <div className="min-w-0">
                    <div className="text-xs sm:text-sm font-extrabold truncate">
                      {lang === 'ar' ? vid.titleAr : vid.titleEn}
                    </div>
                    <div className="text-[11px] font-semibold text-slate-500 dark:text-slate-400 truncate mt-0.5">
                      {vid.channel}
                    </div>
                  </div>
                </button>
              );
            })}
          </div>

          <div className="pt-2 border-t border-slate-200 dark:border-[#232F44] flex flex-col gap-2">
            {onLaunchNativeYouTube && (
              <button
                type="button"
                onClick={onLaunchNativeYouTube}
                className="w-full min-h-[44px] px-3 rounded-xl bg-red-600 hover:bg-red-500 text-white font-extrabold text-xs flex items-center justify-center gap-2 cursor-pointer active:scale-95"
              >
                <Smartphone className="w-4 h-4 shrink-0" />
                <span>{lang === 'ar' ? 'فتح تطبيق YouTube الحقيقي' : 'Open Real YouTube App'}</span>
              </button>
            )}
            <a
              href={externalUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="w-full min-h-[40px] px-3 rounded-xl bg-slate-100 dark:bg-[#1C2536] hover:bg-slate-200 dark:hover:bg-[#253147] text-slate-800 dark:text-slate-200 font-bold text-xs flex items-center justify-center gap-1.5"
            >
              <ExternalLink className="w-3.5 h-3.5" />
              <span>{t.youtube.openExternal}</span>
            </a>
          </div>
        </aside>
      </div>
    </div>
  );
};
