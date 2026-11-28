import React, { useState } from 'react';
import {
  ArrowLeft,
  ArrowRight,
  ExternalLink,
  Globe,
  Home,
  RotateCw,
  Search,
} from 'lucide-react';
import { AppLanguage } from '../../types/automotive';
import { Dictionary } from '../../i18n/translations';

interface BrowserScreenProps {
  lang: AppLanguage;
  t: Dictionary;
  initialUrl?: string;
}

interface ShortcutItem {
  id: string;
  labelAr: string;
  labelEn: string;
  url: string;
}

const SHORTCUTS: ShortcutItem[] = [
  { id: 'google', labelAr: 'جوجل', labelEn: 'Google', url: 'https://www.google.com/webhp?igu=1' },
  { id: 'osm', labelAr: 'خرائط OSM', labelEn: 'OpenStreetMap', url: 'https://www.openstreetmap.org/export/embed.html?bbox=31.20%2C29.96%2C31.50%2C30.10&layer=mapnik' },
  { id: 'wiki', labelAr: 'ويكيبيديا', labelEn: 'Wikipedia', url: 'https://ar.m.wikipedia.org/wiki/%D8%A8%D8%B1%D9%88%D8%AA%D9%88%D9%86_%D8%B3%D8%A7%D8%AC%D8%A7' },
  { id: 'youtube', labelAr: 'يوتيوب', labelEn: 'YouTube', url: 'https://www.youtube-nocookie.com/embed/jfKfPfyJRdk' },
  { id: 'soundcloud', labelAr: 'ساوند كلاود', labelEn: 'SoundCloud', url: 'https://w.soundcloud.com/player/?url=https%3A//api.soundcloud.com/playlists/1017811408&color=%2306b6d4' },
  { id: 'news', labelAr: 'الأخبار', labelEn: 'News', url: 'https://www.aljazeera.net/' },
];

function normalizeUrl(raw: string): string {
  const trimmed = raw.trim();
  if (!trimmed) return SHORTCUTS[0].url;
  if (/^https?:\/\//i.test(trimmed)) return trimmed;
  if (/^[a-z0-9.-]+\.[a-z]{2,}/i.test(trimmed)) return `https://${trimmed}`;
  return `https://www.google.com/search?igu=1&q=${encodeURIComponent(trimmed)}`;
}

export const BrowserScreen: React.FC<BrowserScreenProps> = ({ lang, t, initialUrl }) => {
  const startUrl = initialUrl || SHORTCUTS[2].url;
  const [history, setHistory] = useState<string[]>([startUrl]);
  const [index, setIndex] = useState(0);
  const [addressInput, setAddressInput] = useState(startUrl);
  const [reloadCounter, setReloadCounter] = useState(0);

  const currentUrl = history[index];

  const navigate = (url: string) => {
    const normalized = normalizeUrl(url);
    const next = history.slice(0, index + 1);
    next.push(normalized);
    setHistory(next);
    setIndex(next.length - 1);
    setAddressInput(normalized);
  };

  const handleBack = () => {
    if (index > 0) {
      const nextIdx = index - 1;
      setIndex(nextIdx);
      setAddressInput(history[nextIdx]);
    }
  };

  const handleForward = () => {
    if (index < history.length - 1) {
      const nextIdx = index + 1;
      setIndex(nextIdx);
      setAddressInput(history[nextIdx]);
    }
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    navigate(addressInput);
  };

  const BackIcon = lang === 'ar' ? ArrowRight : ArrowLeft;
  const ForwardIcon = lang === 'ar' ? ArrowLeft : ArrowRight;

  return (
    <div className="h-full w-full flex flex-col gap-2.5 overflow-hidden">
      {/* Top Driver-Friendly Browser Toolbar */}
      <div className="shrink-0 bg-white dark:bg-[#151B26] border border-slate-300 dark:border-[#243045] rounded-2xl p-2 flex flex-col gap-2">
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={handleBack}
            disabled={index === 0}
            aria-label={t.browser.back}
            className="min-h-[46px] min-w-[48px] px-3 rounded-xl bg-slate-100 dark:bg-[#1C2536] disabled:opacity-40 hover:bg-slate-200 dark:hover:bg-[#253147] text-slate-900 dark:text-white flex items-center justify-center cursor-pointer active:scale-95"
          >
            <BackIcon className="w-5 h-5" />
          </button>

          <button
            type="button"
            onClick={handleForward}
            disabled={index >= history.length - 1}
            aria-label={t.browser.forward}
            className="min-h-[46px] min-w-[48px] px-3 rounded-xl bg-slate-100 dark:bg-[#1C2536] disabled:opacity-40 hover:bg-slate-200 dark:hover:bg-[#253147] text-slate-900 dark:text-white flex items-center justify-center cursor-pointer active:scale-95"
          >
            <ForwardIcon className="w-5 h-5" />
          </button>

          <button
            type="button"
            onClick={() => setReloadCounter((c) => c + 1)}
            aria-label={t.browser.reload}
            className="min-h-[46px] min-w-[48px] px-3 rounded-xl bg-slate-100 dark:bg-[#1C2536] hover:bg-slate-200 dark:hover:bg-[#253147] text-slate-900 dark:text-white flex items-center justify-center cursor-pointer active:scale-95"
          >
            <RotateCw className="w-4 h-4" />
          </button>

          <button
            type="button"
            onClick={() => navigate(SHORTCUTS[0].url)}
            aria-label={t.browser.home}
            className="min-h-[46px] min-w-[48px] px-3 rounded-xl bg-slate-100 dark:bg-[#1C2536] hover:bg-slate-200 dark:hover:bg-[#253147] text-sky-600 dark:text-cyan-400 flex items-center justify-center cursor-pointer active:scale-95"
          >
            <Home className="w-5 h-5" />
          </button>

          {/* URL / Search Input */}
          <form onSubmit={handleSubmit} className="flex-1 flex items-center gap-2 min-w-0">
            <div className="relative flex-1 min-w-0">
              <Search className="w-4 h-4 text-slate-400 absolute top-1/2 -translate-y-1/2 start-3.5 pointer-events-none" />
              <input
                type="text"
                dir="ltr"
                value={addressInput}
                onChange={(e) => setAddressInput(e.target.value)}
                placeholder={t.browser.urlPlaceholder}
                className="w-full h-[46px] ps-10 pe-3 rounded-xl bg-slate-100 dark:bg-[#0E141F] border border-slate-300 dark:border-[#29364E] text-sm font-telemetry text-slate-900 dark:text-white focus:outline-none focus:border-cyan-500"
              />
            </div>
            <button
              type="submit"
              className="min-h-[46px] px-5 rounded-xl bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018] font-extrabold text-sm cursor-pointer active:scale-95 whitespace-nowrap shrink-0"
            >
              {t.browser.go}
            </button>
          </form>

          <a
            href={currentUrl}
            target="_blank"
            rel="noopener noreferrer"
            className="min-h-[46px] px-3.5 rounded-xl bg-slate-100 dark:bg-[#1C2536] hover:bg-slate-200 dark:hover:bg-[#253147] text-slate-700 dark:text-slate-200 font-bold text-sm flex items-center gap-1.5 shrink-0 whitespace-nowrap"
          >
            <ExternalLink className="w-4 h-4" />
            <span className="hidden md:inline">{t.browser.openNewTab}</span>
          </a>
        </div>

        {/* Quick Shortcut Buttons */}
        <div className="flex items-center justify-start gap-2 overflow-x-auto no-scrollbar">
          <span className="text-xs font-bold text-slate-500 dark:text-slate-400 shrink-0 px-1">
            {t.browser.shortcuts}:
          </span>
          {SHORTCUTS.map((sc) => {
            const active = currentUrl === sc.url;
            return (
              <button
                key={sc.id}
                type="button"
                onClick={() => navigate(sc.url)}
                className={`min-h-[38px] px-3.5 rounded-xl text-xs font-bold flex items-center gap-1.5 whitespace-nowrap shrink-0 cursor-pointer transition-colors border ${
                  active
                    ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018] border-transparent'
                    : 'bg-slate-100 dark:bg-[#101621] hover:bg-slate-200 dark:hover:bg-[#1B2435] text-slate-700 dark:text-slate-200 border-slate-200 dark:border-[#263248]'
                }`}
              >
                <Globe className="w-3.5 h-3.5 shrink-0" />
                <span>{lang === 'ar' ? sc.labelAr : sc.labelEn}</span>
              </button>
            );
          })}
        </div>
      </div>

      {/* Browser WebView Viewport */}
      <div className="flex-1 min-h-0 rounded-2xl overflow-hidden bg-white dark:bg-[#151B26] border border-slate-300 dark:border-[#243045] flex flex-col">
        <div className="px-3 py-1.5 bg-slate-100 dark:bg-[#101621] border-b border-slate-200 dark:border-[#222E42] text-[11px] font-semibold text-slate-500 dark:text-slate-400 flex items-center justify-between gap-2">
          <span className="truncate">{t.browser.frameNotice}</span>
          <a
            href={currentUrl}
            target="_blank"
            rel="noopener noreferrer"
            className="text-sky-600 dark:text-cyan-400 font-bold whitespace-nowrap shrink-0 hover:underline"
          >
            {t.browser.openNewTab}
          </a>
        </div>
        <iframe
          key={`${currentUrl}-${reloadCounter}`}
          src={currentUrl}
          title="Head Unit Browser"
          className="flex-1 w-full border-0 bg-white"
          sandbox="allow-scripts allow-same-origin allow-forms allow-popups"
        />
      </div>
    </div>
  );
};
