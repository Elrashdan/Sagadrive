import React, { useEffect, useRef, useState } from 'react';
import {
  Bell,
  Check,
  CheckCheck,
  MessageSquare,
  Mic,
  MicOff,
  Play,
  Plus,
  Send,
  Square,
  Trash2,
  Volume2,
  X,
} from 'lucide-react';
import {
  AppLanguage,
  CarNotification,
  NotificationReply,
} from '../../types/automotive';
import { WhatsAppIcon } from '../AppBrandIcons';

interface NotificationsModalProps {
  open: boolean;
  lang: AppLanguage;
  notifications: CarNotification[];
  initialSelectedId?: string | null;
  onSelectNotification: (id: string) => void;
  onMarkAllRead: () => void;
  onSendReply: (notificationId: string, reply: NotificationReply) => void;
  onReadAloud: (item: CarNotification) => void;
  onSimulateIncoming: () => void;
  onClose: () => void;
}

type SpeechRecognitionCtor = new () => {
  lang: string;
  interimResults: boolean;
  maxAlternatives: number;
  continuous: boolean;
  onresult: ((e: { results: ArrayLike<ArrayLike<{ transcript: string }>> }) => void) | null;
  onerror: ((e: { error: string }) => void) | null;
  onend: (() => void) | null;
  start: () => void;
  stop: () => void;
};

function createSyntheticBeepWavUrl(durationSec: number): string {
  // Generates a clean short playable PCM WAV clip if browser microphone capture is unavailable
  const sampleRate = 8000;
  const numSamples = Math.max(4000, Math.min(24000, Math.round(durationSec * sampleRate)));
  const buffer = new ArrayBuffer(44 + numSamples * 2);
  const view = new DataView(buffer);

  const writeStr = (offset: number, s: string) => {
    for (let i = 0; i < s.length; i++) view.setUint8(offset + i, s.charCodeAt(i));
  };

  writeStr(0, 'RIFF');
  view.setUint32(4, 36 + numSamples * 2, true);
  writeStr(8, 'WAVE');
  writeStr(12, 'fmt ');
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true);
  view.setUint16(22, 1, true);
  view.setUint32(24, sampleRate, true);
  view.setUint32(28, sampleRate * 2, true);
  view.setUint16(32, 2, true);
  view.setUint16(34, 16, true);
  writeStr(36, 'data');
  view.setUint32(40, numSamples * 2, true);

  for (let i = 0; i < numSamples; i++) {
    const t = i / sampleRate;
    const env = Math.min(1, t * 10) * Math.max(0, 1 - t / (numSamples / sampleRate));
    const wave =
      Math.sin(2 * Math.PI * (340 + 90 * Math.sin(t * 7)) * t) * 0.25 * env;
    view.setInt16(44 + i * 2, Math.round(wave * 32767), true);
  }

  return URL.createObjectURL(new Blob([buffer], { type: 'audio/wav' }));
}

export const NotificationsModal: React.FC<NotificationsModalProps> = ({
  open,
  lang,
  notifications,
  initialSelectedId,
  onSelectNotification,
  onMarkAllRead,
  onSendReply,
  onReadAloud,
  onSimulateIncoming,
  onClose,
}) => {
  const [selectedId, setSelectedId] = useState<string>(
    initialSelectedId ?? notifications[0]?.id ?? ''
  );
  const [replyMode, setReplyMode] = useState<'voice_text' | 'voice_note'>('voice_text');

  // Voice-to-Text state
  const [draftText, setDraftText] = useState('');
  const [isDictating, setIsDictating] = useState(false);
  const [dictationError, setDictationError] = useState<string | null>(null);
  const recognitionRef = useRef<InstanceType<SpeechRecognitionCtor> | null>(null);

  // Voice Note Recording state
  const [isRecording, setIsRecording] = useState(false);
  const [recordSeconds, setRecordSeconds] = useState(0);
  const [recordedAudioUrl, setRecordedAudioUrl] = useState<string | null>(null);
  const [recordedDuration, setRecordedDuration] = useState(0);
  const [recordStatusMsg, setRecordStatusMsg] = useState<string | null>(null);
  const mediaRecorderRef = useRef<MediaRecorder | null>(null);
  const streamRef = useRef<MediaStream | null>(null);
  const chunksRef = useRef<Blob[]>([]);
  const recordTimerRef = useRef<number | null>(null);
  const simulatedRecordingRef = useRef<boolean>(false);

  // Sync selected notification when opened
  useEffect(() => {
    if (!open) return;
    if (initialSelectedId && notifications.some((n) => n.id === initialSelectedId)) {
      setSelectedId(initialSelectedId);
      onSelectNotification(initialSelectedId);
    } else if (!notifications.some((n) => n.id === selectedId) && notifications[0]) {
      setSelectedId(notifications[0].id);
    }
  }, [open, initialSelectedId, notifications, selectedId, onSelectNotification]);

  // Cleanup active mic / speech recognition on modal close
  useEffect(() => {
    if (open) return;
    try {
      recognitionRef.current?.stop();
    } catch {
      // ignore
    }
    if (recordTimerRef.current) {
      window.clearInterval(recordTimerRef.current);
      recordTimerRef.current = null;
    }
    if (mediaRecorderRef.current && mediaRecorderRef.current.state !== 'inactive') {
      try {
        mediaRecorderRef.current.stop();
      } catch {
        // ignore
      }
    }
    streamRef.current?.getTracks().forEach((tr) => tr.stop());
    streamRef.current = null;
    setIsDictating(false);
    setIsRecording(false);
  }, [open]);

  if (!open) return null;

  const activeItem =
    notifications.find((n) => n.id === selectedId) ?? notifications[0] ?? null;

  const quickReplies =
    lang === 'ar'
      ? [
          'أنا أقود الآن، سأصل خلال 10 دقائق',
          'في الطريق إليك الآن',
          'سأتصل بك فور التوقف',
          'تمام، شكراً لك',
        ]
      : [
          'Driving now, arriving in 10 mins',
          'On my way right now',
          'Will call you once parked',
          'Got it, thank you',
        ];

  const handleToggleDictation = () => {
    if (isDictating) {
      try {
        recognitionRef.current?.stop();
      } catch {
        // ignore
      }
      setIsDictating(false);
      return;
    }

    const SpeechCtor =
      (window as unknown as { SpeechRecognition?: SpeechRecognitionCtor }).SpeechRecognition ||
      (window as unknown as { webkitSpeechRecognition?: SpeechRecognitionCtor })
        .webkitSpeechRecognition;

    if (!SpeechCtor) {
      setDictationError(
        lang === 'ar'
          ? 'التعرف الصوتي غير متاح في هذا المتصفح — يمكنك اختيار رد سريع أو الكتابة أدناه.'
          : 'Speech-to-text is unavailable in this browser — pick a quick reply or type below.'
      );
      return;
    }

    setDictationError(null);
    const rec = new SpeechCtor();
    rec.lang = lang === 'ar' ? 'ar-EG' : 'en-US';
    rec.interimResults = true;
    rec.continuous = false;
    rec.maxAlternatives = 1;

    rec.onresult = (event) => {
      let combined = '';
      for (let i = 0; i < event.results.length; i++) {
        combined += event.results[i][0].transcript;
      }
      setDraftText(combined.trim());
    };

    rec.onerror = () => {
      setIsDictating(false);
      setDictationError(
        lang === 'ar'
          ? 'تعذر الوصول للميكروفون — استخدم الردود السريعة أو أذِن بالميكروفون.'
          : 'Microphone unavailable — allow mic access or tap a quick reply below.'
      );
    };

    rec.onend = () => {
      setIsDictating(false);
    };

    recognitionRef.current = rec;
    try {
      setIsDictating(true);
      rec.start();
    } catch {
      setIsDictating(false);
    }
  };

  const handleStartVoiceNote = async () => {
    setRecordedAudioUrl(null);
    setRecordedDuration(0);
    setRecordSeconds(0);
    setRecordStatusMsg(null);
    simulatedRecordingRef.current = false;

    const startTimer = () => {
      if (recordTimerRef.current) window.clearInterval(recordTimerRef.current);
      recordTimerRef.current = window.setInterval(() => {
        setRecordSeconds((s) => s + 1);
      }, 1000);
    };

    if (
      typeof navigator !== 'undefined' &&
      navigator.mediaDevices &&
      typeof navigator.mediaDevices.getUserMedia === 'function' &&
      typeof MediaRecorder !== 'undefined'
    ) {
      try {
        const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
        streamRef.current = stream;
        chunksRef.current = [];
        const recorder = new MediaRecorder(stream);
        recorder.ondataavailable = (ev) => {
          if (ev.data.size > 0) chunksRef.current.push(ev.data);
        };
        recorder.onstop = () => {
          const blob = new Blob(chunksRef.current, {
            type: recorder.mimeType || 'audio/webm',
          });
          const url = URL.createObjectURL(blob);
          setRecordedAudioUrl(url);
          stream.getTracks().forEach((tr) => tr.stop());
          streamRef.current = null;
        };
        mediaRecorderRef.current = recorder;
        recorder.start();
        setIsRecording(true);
        startTimer();
        return;
      } catch {
        // Fall through to sandbox-safe voice-note simulator so testing always works
      }
    }

    // Fallback when microphone permission is blocked in preview iframe
    simulatedRecordingRef.current = true;
    setIsRecording(true);
    setRecordStatusMsg(
      lang === 'ar'
        ? 'وضع التسجيل التجريبي (الميكروفون محجوب بالمعاينة — يعمل الميكروفون الحقيقي على أندرويد)'
        : 'Preview recorder fallback (mic blocked in iframe — real MediaRecorder runs on Android)'
    );
    startTimer();
  };

  const handleStopVoiceNote = () => {
    if (recordTimerRef.current) {
      window.clearInterval(recordTimerRef.current);
      recordTimerRef.current = null;
    }
    const finalDur = Math.max(1, recordSeconds);
    setRecordedDuration(finalDur);
    setIsRecording(false);

    if (simulatedRecordingRef.current) {
      setRecordedAudioUrl(createSyntheticBeepWavUrl(Math.min(3, finalDur)));
      return;
    }

    if (mediaRecorderRef.current && mediaRecorderRef.current.state !== 'inactive') {
      mediaRecorderRef.current.stop();
    }
  };

  const handleSendVoiceText = () => {
    if (!activeItem || !draftText.trim()) return;
    onSendReply(activeItem.id, {
      id: `rep-${Date.now()}`,
      mode: 'voice_text',
      text: draftText.trim(),
      sentAt: Date.now(),
    });
    setDraftText('');
  };

  const handleSendVoiceNote = () => {
    if (!activeItem || !recordedAudioUrl) return;
    onSendReply(activeItem.id, {
      id: `rep-${Date.now()}`,
      mode: 'voice_note',
      audioUrl: recordedAudioUrl,
      durationSec: Math.max(1, recordedDuration),
      sentAt: Date.now(),
    });
    setRecordedAudioUrl(null);
    setRecordedDuration(0);
    setRecordSeconds(0);
  };

  const formatTime = (ts: number) =>
    new Date(ts).toLocaleTimeString(lang === 'ar' ? 'ar-EG' : 'en-US', {
      hour: 'numeric',
      minute: '2-digit',
    });

  const renderAppIcon = (app: CarNotification['app']) => {
    if (app === 'whatsapp') return <WhatsAppIcon className="w-8 h-8" />;
    if (app === 'telegram') {
      return (
        <div className="w-8 h-8 rounded-xl bg-sky-500 text-white flex items-center justify-center">
          <Send className="w-4 h-4" />
        </div>
      );
    }
    if (app === 'messages') {
      return (
        <div className="w-8 h-8 rounded-xl bg-emerald-500 text-white flex items-center justify-center">
          <MessageSquare className="w-4 h-4" />
        </div>
      );
    }
    return (
      <div className="w-8 h-8 rounded-xl bg-amber-500 text-slate-950 flex items-center justify-center">
        <Bell className="w-4 h-4" />
      </div>
    );
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="notif-modal-title"
      className="fixed inset-0 z-50 bg-black/72 backdrop-blur-md flex items-center justify-center p-3 sm:p-5"
    >
      <div className="w-full max-w-4xl h-[88vh] rounded-[30px] liquid-glass shadow-2xl flex flex-col overflow-hidden">
        {/* Header */}
        <div className="px-5 py-3.5 border-b border-slate-200/70 dark:border-white/[0.1] flex items-center justify-between gap-3 shrink-0">
          <div className="flex items-center gap-3 min-w-0">
            <div className="w-10 h-10 rounded-2xl bg-sky-600/15 dark:bg-cyan-500/20 text-sky-600 dark:text-cyan-400 flex items-center justify-center shrink-0">
              <Bell className="w-5 h-5" />
            </div>
            <div className="min-w-0 text-start">
              <h2
                id="notif-modal-title"
                className="text-base sm:text-lg font-extrabold text-slate-900 dark:text-white truncate"
              >
                {lang === 'ar'
                  ? 'مركز الإشعارات والرد الصوتي'
                  : 'Notifications & Hands-Free Voice Reply'}
              </h2>
              <p className="text-xs font-semibold text-slate-500 dark:text-slate-400 truncate">
                {lang === 'ar'
                  ? 'استمع للرسائل ورد بالتسجيل الصوتي أو تحويل الصوت إلى نص دون مغادرة القيادة'
                  : 'Listen via TTS and reply with Voice Recording or Voice-to-Text while driving'}
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={onSimulateIncoming}
              className="min-h-[42px] px-3.5 rounded-xl bg-slate-200/80 dark:bg-white/[0.08] hover:bg-slate-300 dark:hover:bg-white/[0.14] text-slate-800 dark:text-white text-xs font-extrabold flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
            >
              <Plus className="w-4 h-4 shrink-0" />
              <span>{lang === 'ar' ? 'تجربة رسالة جديدة' : 'Simulate Message'}</span>
            </button>

            <button
              type="button"
              onClick={onMarkAllRead}
              title={lang === 'ar' ? 'تحديد الكل كمقروء' : 'Mark all read'}
              className="min-h-[42px] px-3 rounded-xl bg-slate-200/80 dark:bg-white/[0.08] hover:bg-slate-300 dark:hover:bg-white/[0.14] text-slate-700 dark:text-slate-200 text-xs font-extrabold flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
            >
              <CheckCheck className="w-4 h-4 shrink-0" />
              <span className="hidden sm:inline">
                {lang === 'ar' ? 'قراءة الكل' : 'Mark Read'}
              </span>
            </button>

            <button
              type="button"
              onClick={onClose}
              aria-label={lang === 'ar' ? 'إغلاق' : 'Close'}
              className="min-h-[42px] min-w-[42px] rounded-full bg-slate-200/80 dark:bg-white/[0.08] text-slate-700 dark:text-slate-200 flex items-center justify-center cursor-pointer"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
        </div>

        {/* Body Split: Notification List + Selected Message & Voice Reply Composer */}
        <div className="flex-1 min-h-0 flex flex-col md:flex-row overflow-hidden">
          {/* Left/Start List */}
          <aside className="md:w-[38%] shrink-0 border-b md:border-b-0 md:border-e border-slate-200/70 dark:border-white/[0.1] p-3 flex md:flex-col gap-2 overflow-x-auto md:overflow-y-auto auto-scroll">
            {notifications.map((item) => {
              const isSelected = activeItem?.id === item.id;
              return (
                <button
                  key={item.id}
                  type="button"
                  onClick={() => {
                    setSelectedId(item.id);
                    onSelectNotification(item.id);
                  }}
                  className={`min-w-[230px] md:min-w-0 p-3 rounded-2xl text-start transition-colors cursor-pointer border flex items-start gap-3 ${
                    isSelected
                      ? 'bg-sky-500/12 dark:bg-cyan-500/15 border-sky-500/60 dark:border-cyan-400/50'
                      : 'bg-white/55 dark:bg-white/[0.04] border-transparent hover:bg-white/80 dark:hover:bg-white/[0.08]'
                  }`}
                >
                  <div className="shrink-0 mt-0.5">{renderAppIcon(item.app)}</div>
                  <div className="min-w-0 flex-1">
                    <div className="flex items-center justify-between gap-2">
                      <span className="text-sm font-extrabold text-slate-900 dark:text-white truncate">
                        {lang === 'ar' ? item.senderAr : item.senderEn}
                      </span>
                      <span className="text-[11px] font-semibold text-slate-500 dark:text-slate-400 shrink-0 tabular-nums">
                        {formatTime(item.receivedAt)}
                      </span>
                    </div>
                    <p className="text-xs font-semibold text-slate-600 dark:text-slate-300 line-clamp-2 mt-0.5">
                      {lang === 'ar' ? item.messageAr : item.messageEn}
                    </p>
                    <div className="flex items-center gap-2 mt-1.5 text-[11px] font-bold text-slate-500 dark:text-slate-400">
                      {item.unread && (
                        <span className="text-sky-600 dark:text-cyan-400">
                          {lang === 'ar' ? 'جديد' : 'Unread'}
                        </span>
                      )}
                      {item.replies.length > 0 && (
                        <span>
                          {lang === 'ar'
                            ? `${item.replies.length} رد مرسل`
                            : `${item.replies.length} sent`}
                        </span>
                      )}
                    </div>
                  </div>
                </button>
              );
            })}
          </aside>

          {/* Right/End Conversation & Dual Voice Reply Composer */}
          {activeItem ? (
            <div className="flex-1 min-w-0 min-h-0 flex flex-col justify-between p-4 gap-3 overflow-y-auto auto-scroll">
              {/* Message Card + Replies Thread */}
              <div className="flex flex-col gap-3">
                <div className="p-4 rounded-2xl bg-white/70 dark:bg-white/[0.05] border border-slate-200/80 dark:border-white/[0.1] flex flex-col gap-2.5">
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2.5 min-w-0">
                      {renderAppIcon(activeItem.app)}
                      <div className="min-w-0 text-start">
                        <div className="text-sm font-extrabold text-slate-900 dark:text-white truncate">
                          {lang === 'ar' ? activeItem.senderAr : activeItem.senderEn}
                        </div>
                        <div className="text-xs font-semibold text-slate-500 dark:text-slate-400">
                          {formatTime(activeItem.receivedAt)}
                        </div>
                      </div>
                    </div>

                    <button
                      type="button"
                      onClick={() => onReadAloud(activeItem)}
                      className="min-h-[42px] px-3.5 rounded-xl bg-sky-600/12 dark:bg-cyan-500/18 text-sky-700 dark:text-cyan-300 font-extrabold text-xs flex items-center gap-1.5 cursor-pointer active:scale-95 whitespace-nowrap"
                    >
                      <Volume2 className="w-4 h-4 shrink-0" />
                      <span>{lang === 'ar' ? 'قراءة الرسالة صوتياً' : 'Read Aloud'}</span>
                    </button>
                  </div>

                  <p className="text-sm sm:text-base font-bold text-slate-900 dark:text-slate-100 leading-relaxed text-start">
                    {lang === 'ar' ? activeItem.messageAr : activeItem.messageEn}
                  </p>
                </div>

                {/* Sent Replies Thread */}
                {activeItem.replies.length > 0 && (
                  <div className="flex flex-col gap-2">
                    {activeItem.replies.map((rep) => (
                      <div
                        key={rep.id}
                        className="ms-auto max-w-[88%] p-3 rounded-2xl bg-sky-600/15 dark:bg-cyan-500/18 border border-sky-500/30 dark:border-cyan-400/30 text-start"
                      >
                        <div className="flex items-center justify-between gap-3 text-[11px] font-bold text-sky-700 dark:text-cyan-300 mb-1">
                          <span>
                            {rep.mode === 'voice_note'
                              ? lang === 'ar'
                                ? `رسالة صوتية (${rep.durationSec ?? 2}ث)`
                                : `Voice Note (${rep.durationSec ?? 2}s)`
                              : lang === 'ar'
                              ? 'رد عبر الصوت إلى نص'
                              : 'Voice-to-Text Reply'}
                          </span>
                          <span className="flex items-center gap-1 tabular-nums">
                            <Check className="w-3.5 h-3.5" />
                            {formatTime(rep.sentAt)}
                          </span>
                        </div>
                        {rep.text && (
                          <p className="text-sm font-bold text-slate-900 dark:text-white">
                            {rep.text}
                          </p>
                        )}
                        {rep.audioUrl && (
                          <audio
                            controls
                            src={rep.audioUrl}
                            className="h-9 w-full max-w-[260px] mt-1"
                          />
                        )}
                      </div>
                    ))}
                  </div>
                )}
              </div>

              {/* Dual Reply Mode Composer: Voice-to-Text OR Voice Note Recording */}
              <div className="p-3.5 rounded-2xl bg-slate-100/85 dark:bg-black/35 border border-slate-200 dark:border-white/[0.1] flex flex-col gap-3">
                {/* Mode Segmented Control */}
                <div className="grid grid-cols-2 gap-1.5 p-1 rounded-xl bg-slate-200/80 dark:bg-white/[0.06]">
                  <button
                    type="button"
                    onClick={() => setReplyMode('voice_text')}
                    className={`min-h-[42px] px-3 rounded-lg text-xs font-extrabold flex items-center justify-center gap-1.5 cursor-pointer transition-colors whitespace-nowrap ${
                      replyMode === 'voice_text'
                        ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                        : 'text-slate-600 dark:text-slate-300'
                    }`}
                  >
                    <MessageSquare className="w-4 h-4 shrink-0" />
                    <span>{lang === 'ar' ? 'رد بالصوت إلى نص' : 'Voice-to-Text Reply'}</span>
                  </button>

                  <button
                    type="button"
                    onClick={() => setReplyMode('voice_note')}
                    className={`min-h-[42px] px-3 rounded-lg text-xs font-extrabold flex items-center justify-center gap-1.5 cursor-pointer transition-colors whitespace-nowrap ${
                      replyMode === 'voice_note'
                        ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                        : 'text-slate-600 dark:text-slate-300'
                    }`}
                  >
                    <Mic className="w-4 h-4 shrink-0" />
                    <span>{lang === 'ar' ? 'رد بتسجيل صوتي' : 'Voice Note Record'}</span>
                  </button>
                </div>

                {replyMode === 'voice_text' ? (
                  <div className="flex flex-col gap-2.5">
                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        onClick={handleToggleDictation}
                        className={`min-h-[48px] px-4 rounded-xl font-extrabold text-xs flex items-center gap-2 shrink-0 cursor-pointer active:scale-95 whitespace-nowrap ${
                          isDictating
                            ? 'bg-red-500 text-white shadow-lg shadow-red-500/35'
                            : 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                        }`}
                      >
                        {isDictating ? (
                          <MicOff className="w-4 h-4 shrink-0" />
                        ) : (
                          <Mic className="w-4 h-4 shrink-0" />
                        )}
                        <span>
                          {isDictating
                            ? lang === 'ar'
                              ? 'إيقاف الإملاء...'
                              : 'Listening...'
                            : lang === 'ar'
                            ? 'اضغط وتحدث'
                            : 'Tap & Speak'}
                        </span>
                      </button>

                      <input
                        type="text"
                        value={draftText}
                        onChange={(e) => setDraftText(e.target.value)}
                        onKeyDown={(e) => {
                          if (e.key === 'Enter') handleSendVoiceText();
                        }}
                        placeholder={
                          lang === 'ar'
                            ? 'سيظهر النص المُملى هنا أو اختر رداً سريعاً...'
                            : 'Dictated text appears here or pick a quick reply...'
                        }
                        className="flex-1 min-w-0 min-h-[48px] px-3.5 rounded-xl bg-white dark:bg-[#0D1320] border border-slate-300 dark:border-white/[0.14] text-sm font-semibold text-slate-900 dark:text-white focus:outline-none focus:ring-2 focus:ring-cyan-500"
                      />

                      <button
                        type="button"
                        onClick={handleSendVoiceText}
                        disabled={!draftText.trim()}
                        className="min-h-[48px] px-4 rounded-xl bg-emerald-600 hover:bg-emerald-500 disabled:opacity-40 text-white font-extrabold text-xs flex items-center gap-1.5 shrink-0 cursor-pointer whitespace-nowrap"
                      >
                        <Send className="w-4 h-4 shrink-0" />
                        <span>{lang === 'ar' ? 'إرسال' : 'Send'}</span>
                      </button>
                    </div>

                    {dictationError && (
                      <p className="text-xs font-semibold text-amber-600 dark:text-amber-400 text-start">
                        {dictationError}
                      </p>
                    )}

                    {/* Quick One-Tap Driving Replies */}
                    <div className="flex flex-wrap gap-1.5">
                      {quickReplies.map((phrase) => (
                        <button
                          key={phrase}
                          type="button"
                          onClick={() => setDraftText(phrase)}
                          className="min-h-[36px] px-3 rounded-xl bg-white/80 dark:bg-white/[0.06] hover:bg-sky-500/15 dark:hover:bg-cyan-500/20 border border-slate-200 dark:border-white/[0.1] text-xs font-bold text-slate-700 dark:text-slate-200 cursor-pointer"
                        >
                          {phrase}
                        </button>
                      ))}
                    </div>
                  </div>
                ) : (
                  <div className="flex flex-col gap-2.5">
                    <div className="flex flex-wrap items-center justify-between gap-3">
                      {!isRecording ? (
                        <button
                          type="button"
                          onClick={handleStartVoiceNote}
                          className="min-h-[50px] px-5 rounded-xl bg-red-600 hover:bg-red-500 text-white font-extrabold text-sm flex items-center gap-2 cursor-pointer active:scale-95 whitespace-nowrap"
                        >
                          <Mic className="w-5 h-5 shrink-0" />
                          <span>
                            {lang === 'ar' ? 'بدء تسجيل رسالة صوتية' : 'Start Voice Recording'}
                          </span>
                        </button>
                      ) : (
                        <button
                          type="button"
                          onClick={handleStopVoiceNote}
                          className="min-h-[50px] px-5 rounded-xl bg-slate-900 dark:bg-white text-white dark:text-slate-900 font-extrabold text-sm flex items-center gap-2 cursor-pointer active:scale-95 whitespace-nowrap"
                        >
                          <Square className="w-4 h-4 fill-current shrink-0" />
                          <span className="tabular-nums">
                            {lang === 'ar'
                              ? `إيقاف التسجيل (${recordSeconds}ث)`
                              : `Stop Recording (${recordSeconds}s)`}
                          </span>
                        </button>
                      )}

                      {recordedAudioUrl && !isRecording && (
                        <div className="flex items-center gap-2 flex-1 min-w-[220px] justify-end">
                          <audio controls src={recordedAudioUrl} className="h-10 max-w-[210px]" />
                          <button
                            type="button"
                            onClick={() => {
                              setRecordedAudioUrl(null);
                              setRecordedDuration(0);
                            }}
                            aria-label={lang === 'ar' ? 'حذف التسجيل' : 'Discard recording'}
                            className="min-h-[44px] min-w-[44px] rounded-xl bg-slate-200 dark:bg-white/[0.1] text-slate-700 dark:text-slate-200 flex items-center justify-center cursor-pointer"
                          >
                            <Trash2 className="w-4 h-4" />
                          </button>
                          <button
                            type="button"
                            onClick={handleSendVoiceNote}
                            className="min-h-[44px] px-4 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white font-extrabold text-xs flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
                          >
                            <Play className="w-3.5 h-3.5 fill-current shrink-0" />
                            <span>{lang === 'ar' ? 'إرسال الصوت' : 'Send Voice'}</span>
                          </button>
                        </div>
                      )}
                    </div>

                    {recordStatusMsg && (
                      <p className="text-xs font-semibold text-amber-600 dark:text-amber-400 text-start">
                        {recordStatusMsg}
                      </p>
                    )}
                  </div>
                )}
              </div>
            </div>
          ) : (
            <div className="flex-1 flex items-center justify-center text-sm font-bold text-slate-500">
              {lang === 'ar' ? 'لا توجد إشعارات حالياً' : 'No notifications right now'}
            </div>
          )}
        </div>
      </div>
    </div>
  );
};
