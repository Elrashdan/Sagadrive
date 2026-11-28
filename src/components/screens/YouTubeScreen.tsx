import React, { useRef, useState } from 'react';
import {
  ArrowLeft,
  ArrowRight,
  ExternalLink,
  Home,
  Maximize2,
  PlayCircle,
  RotateCw,
  Search,
} from 'lucide-react';
import { AppLanguage } from '../../types/automotive';
import { Dictionary } from '../../i18n/translations';

interface YouTubeScreenProps {
  lang: AppLanguage;
  t: Dictionary;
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
    videoId: 'jfKfPfyJRdk',
    titleAr: 'موسيقى هادئة للقيادة الليلية',
    titleEn: 'Night Drive Lofi Radio',
    channel: 'Lofi Girl · Live',
  },
  {
    id: 'quran',
    videoId: 'bQ4i0hD9Y0I',
    titleAr: 'تلاوة هادئة للقرآن الكريم',
    titleEn: 'Peaceful Quran Recitation',
    channel: 'Quran Audio',
  },
  {
    id: 'drive',
    videoId: '4xDzrJKXOOY',
    titleAr: 'موسيقى Synthwave للطرق السريعة',
    titleEn: 'Highway Synthwave Mix',
    channel: 'Synthwave Radio',
  },
  {
    id: 'jazz',
    videoId: 'Dx5qFachd3A',
    titleAr: 'موسيقى جاز راقية للقيادة',
    titleEn: 'Smooth Driving Jazz',
    channel: 'Cafe Music',
  },
];

function extractYouTubeId(input: string): string | null {
  const trimmed = input.trim();
  const patterns = [
    /(?:youtube\.com\/watch\?v=|youtu\.be\/|youtube\.com\/embed\/)([a-zA-Z0-9_-]{11})/,
    /^([a-zA-Z0-9_-]{11})$/,
  ];
  for (const regex of patterns) {
    const match = trimmed.match(regex);
    if (match) return match[1];
  }
  return null;
}

export const YouTubeScreen: React.FC<YouTubeScreenProps> = ({ lang, t }) => {
  const [history, setHistory] = useState<string[]>([QUICK_VIDEOS[0].videoId]);
  const [historyIndex, setHistoryIndex] = useState(0);
  const [searchInput, setSearchInput] = useState('');
  const [reloadKey, setReloadKey] = useState(0);
  const playerContainerRef = useRef<HTMLDivElement | null>(null);

  const currentVideoId = history[historyIndex];
  const embedUrl = `https://www.youtube-nocookie.com/embed/${currentVideoId}?autoplay=0&rel=0&modestbranding=1&playsinline=1`;
  const externalUrl = `https://m.youtube.com/watch?v=${currentVideoId}`;

  const navigateToVideo = (videoId: string) => {
    const nextHistory = history.slice(0, historyIndex + 1);
    nextHistory.push(videoId);
    setHistory(nextHistory);
    setHistoryIndex(nextHistory.length - 1);
  };

  const handleBack = () => {
    if (historyIndex > 0) {
      setHistoryIndex(historyIndex - 1);
    }
  };

  const handleHome = () => {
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
    const extracted = extractYouTubeId(searchInput);
    if (extracted) {
      navigateToVideo(extracted);
      setSearchInput('');
      return;
    }
    // Match against quick picks by keyword if plain text search
    const q = searchInput.trim().toLowerCase();
    const found = QUICK_VIDEOS.find(
      (v) =>
        v.titleAr.toLowerCase().includes(q) ||
        v.titleEn.toLowerCase().includes(q) ||
        v.channel.toLowerCase().includes(q)
    );
    if (found) {
      navigateToVideo(found.videoId);
      setSearchInput('');
    }
  };

  const BackIcon = lang === 'ar' ? ArrowRight : ArrowLeft;

  return (
    <div className="h-full w-full flex flex-col gap-2.5 overflow-hidden">
      {/* Large Driver-Friendly YouTube Toolbar */}
      <div className="shrink-0 flex items-center justify-between gap-2 bg-white dark:bg-[#151B26] border border-slate-300 dark:border-[#243045] rounded-2xl p-2">
        <div className="flex items-center gap-2 shrink-0">
          <button
            type="button"
            onClick={handleBack}
            disabled={historyIndex === 0}
            className="min-h-[46px] px-4 rounded-xl bg-slate-100 dark:bg-[#1C2536] disabled:opacity-40 hover:bg-slate-200 dark:hover:bg-[#253147] text-slate-900 dark:text-white font-bold text-sm flex items-center gap-1.5 cursor-pointer transition-transform active:scale-95 whitespace-nowrap"
          >
            <BackIcon className="w-5 h-5" />
            <span>{t.youtube.back}</span>
          </button>

          <button
            type="button"
            onClick={handleHome}
            className="min-h-[46px] px-4 rounded-xl bg-slate-100 dark:bg-[#1C2536] hover:bg-slate-200 dark:hover:bg-[#253147] text-slate-900 dark:text-white font-bold text-sm flex items-center gap-1.5 cursor-pointer transition-transform active:scale-95 whitespace-nowrap"
          >
            <Home className="w-5 h-5 text-red-500" />
            <span>{t.youtube.home}</span>
          </button>

          <button
            type="button"
            onClick={handleReload}
            className="min-h-[46px] px-4 rounded-xl bg-slate-100 dark:bg-[#1C2536] hover:bg-slate-200 dark:hover:bg-[#253147] text-slate-900 dark:text-white font-bold text-sm flex items-center gap-1.5 cursor-pointer transition-transform active:scale-95 whitespace-nowrap"
          >
            <RotateCw className="w-4 h-4" />
            <span className="hidden md:inline">{t.youtube.reload}</span>
          </button>
        </div>

        {/* Search / Video URL Bar */}
        <form onSubmit={handleSearchSubmit} className="flex-1 flex items-center gap-2 min-w-0">
          <div className="relative flex-1 min-w-0">
            <Search className="w-4 h-4 text-slate-400 absolute top-1/2 -translate-y-1/2 start-3.5 pointer-events-none" />
            <input
              type="text"
              value={searchInput}
              onChange={(e) => setSearchInput(e.target.value)}
              placeholder={t.youtube.searchPlaceholder}
              className="w-full h-[46px] ps-10 pe-3 rounded-xl bg-slate-100 dark:bg-[#0E141F] border border-slate-300 dark:border-[#29364E] text-sm font-semibold text-slate-900 dark:text-white placeholder:text-slate-400 focus:outline-none focus:border-cyan-500"
            />
          </div>
          <button
            type="button"
            onClick={handleFullscreen}
            className="min-h-[46px] px-4 rounded-xl bg-red-600 hover:bg-red-500 text-white font-bold text-sm flex items-center gap-1.5 cursor-pointer transition-transform active:scale-95 shrink-0 whitespace-nowrap"
          >
            <Maximize2 className="w-4 h-4" />
            <span className="hidden sm:inline">{t.youtube.fullscreen}</span>
          </button>
          <a
            href={externalUrl}
            target="_blank"
            rel="noopener noreferrer"
            className="min-h-[46px] px-3.5 rounded-xl bg-slate-100 dark:bg-[#1C2536] hover:bg-slate-200 dark:hover:bg-[#253147] text-slate-700 dark:text-slate-200 font-bold text-sm flex items-center gap-1.5 shrink-0 whitespace-nowrap"
            title={t.youtube.openExternal}
          >
            <ExternalLink className="w-4 h-4" />
          </a>
        </form>
      </div>

      {/* Main Split: Full-Area Video Player + Driver Quick Picks Sidebar */}
      <div className="flex-1 min-h-0 flex gap-2.5 overflow-hidden">
        <div
          ref={playerContainerRef}
          className="flex-[72] min-w-0 h-full rounded-2xl overflow-hidden bg-black border border-slate-300 dark:border-[#243045] relative"
        >
          <iframe
            key={`${currentVideoId}-${reloadKey}`}
            src={embedUrl}
            title="YouTube Automotive Player"
            className="w-full h-full border-0"
            allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; fullscreen"
            allowFullScreen
          />
        </div>

        {/* Quick Picks Rail */}
        <aside className="flex-[28] min-w-[210px] h-full rounded-2xl bg-white dark:bg-[#151B26] border border-slate-300 dark:border-[#243045] p-3 flex flex-col gap-2 overflow-y-auto auto-scroll">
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
                className={`w-full min-h-[64px] p-3 rounded-xl text-start flex items-center gap-3 transition-all cursor-pointer border ${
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
                  <div className="text-sm font-extrabold truncate">
                    {lang === 'ar' ? vid.titleAr : vid.titleEn}
                  </div>
                  <div className="text-xs font-semibold text-slate-500 dark:text-slate-400 truncate mt-0.5">
                    {vid.channel}
                  </div>
                </div>
              </button>
            );
          })}
        </aside>
      </div>
    </div>
  );
};
