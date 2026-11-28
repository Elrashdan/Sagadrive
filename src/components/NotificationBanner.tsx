import React from 'react';
import { Bell, MessageSquare, Mic, Send, Volume2, X } from 'lucide-react';
import { AppLanguage, CarNotification } from '../types/automotive';
import { WhatsAppIcon } from './AppBrandIcons';

interface NotificationBannerProps {
  notification: CarNotification | null;
  lang: AppLanguage;
  onReadAloud: (item: CarNotification) => void;
  onReply: (item: CarNotification) => void;
  onDismiss: () => void;
}

export const NotificationBanner: React.FC<NotificationBannerProps> = ({
  notification,
  lang,
  onReadAloud,
  onReply,
  onDismiss,
}) => {
  if (!notification) return null;

  const sender = lang === 'ar' ? notification.senderAr : notification.senderEn;
  const message = lang === 'ar' ? notification.messageAr : notification.messageEn;

  const appLabel =
    notification.app === 'whatsapp'
      ? 'WhatsApp'
      : notification.app === 'telegram'
      ? 'Telegram'
      : notification.app === 'messages'
      ? lang === 'ar'
        ? 'الرسائل'
        : 'Messages'
      : lang === 'ar'
      ? 'النظام'
      : 'System';

  return (
    <div
      role="status"
      aria-live="polite"
      className="fixed top-3 inset-x-4 sm:inset-x-auto sm:start-1/2 sm:-translate-x-1/2 rtl:sm:translate-x-1/2 z-50 w-auto sm:w-[min(640px,92vw)]"
    >
      <div className="liquid-glass rounded-[24px] px-3.5 py-2.5 shadow-2xl border border-white/40 dark:border-white/[0.16] flex items-center gap-3">
        {/* Authentic App Icon */}
        <div className="w-11 h-11 rounded-2xl liquid-glass-tile flex items-center justify-center shrink-0">
          {notification.app === 'whatsapp' ? (
            <WhatsAppIcon className="w-9 h-9" />
          ) : notification.app === 'telegram' ? (
            <div className="w-9 h-9 rounded-xl bg-sky-500 text-white flex items-center justify-center">
              <Send className="w-5 h-5" />
            </div>
          ) : notification.app === 'messages' ? (
            <div className="w-9 h-9 rounded-xl bg-emerald-500 text-white flex items-center justify-center">
              <MessageSquare className="w-5 h-5" />
            </div>
          ) : (
            <div className="w-9 h-9 rounded-xl bg-amber-500 text-slate-950 flex items-center justify-center">
              <Bell className="w-5 h-5" />
            </div>
          )}
        </div>

        {/* Sender & Message Snippet */}
        <div className="min-w-0 flex-1 text-start">
          <div className="flex items-center gap-2 text-xs text-slate-500 dark:text-slate-400">
            <span className="font-extrabold text-slate-900 dark:text-white text-sm truncate">
              {sender}
            </span>
            <span aria-hidden="true">·</span>
            <span className="font-semibold shrink-0">{appLabel}</span>
          </div>
          <p className="text-xs sm:text-sm font-semibold text-slate-700 dark:text-slate-200 truncate mt-0.5">
            {message}
          </p>
        </div>

        {/* Hands-Free Actions: Read Aloud, Voice Reply, Dismiss */}
        <div className="flex items-center gap-1.5 shrink-0">
          <button
            type="button"
            onClick={() => onReadAloud(notification)}
            title={lang === 'ar' ? 'قراءة صوتية' : 'Read Aloud'}
            aria-label={lang === 'ar' ? 'قراءة صوتية' : 'Read Aloud'}
            className="min-h-[44px] min-w-[44px] px-2.5 rounded-xl bg-slate-200/85 dark:bg-white/[0.1] hover:bg-slate-300 dark:hover:bg-white/[0.18] text-slate-800 dark:text-white flex items-center justify-center gap-1.5 text-xs font-extrabold cursor-pointer active:scale-95"
          >
            <Volume2 className="w-4 h-4 text-sky-600 dark:text-cyan-400 shrink-0" />
            <span className="hidden sm:inline whitespace-nowrap">
              {lang === 'ar' ? 'استماع' : 'Listen'}
            </span>
          </button>

          <button
            type="button"
            onClick={() => onReply(notification)}
            className="min-h-[44px] px-3.5 rounded-xl bg-sky-600 dark:bg-cyan-500 hover:brightness-110 text-white dark:text-[#041018] flex items-center justify-center gap-1.5 text-xs font-extrabold cursor-pointer active:scale-95 whitespace-nowrap"
          >
            <Mic className="w-4 h-4 shrink-0" />
            <span>{lang === 'ar' ? 'رد صوتي' : 'Voice Reply'}</span>
          </button>

          <button
            type="button"
            onClick={onDismiss}
            aria-label={lang === 'ar' ? 'إغلاق' : 'Dismiss'}
            className="min-h-[44px] min-w-[44px] rounded-xl bg-slate-200/70 dark:bg-white/[0.08] text-slate-600 dark:text-slate-300 flex items-center justify-center cursor-pointer active:scale-95"
          >
            <X className="w-4 h-4" />
          </button>
        </div>
      </div>
    </div>
  );
};
