import React, { useCallback, useEffect, useRef, useState } from 'react';
import { CheckCircle2, Mic, MicOff, Sparkles, Volume2, X } from 'lucide-react';
import { AppLanguage } from '../../types/automotive';

interface VoiceCommandModalProps {
  open: boolean;
  lang: AppLanguage;
  onExecuteCommand: (transcript: string) => { matched: boolean; reply: string };
  onClose: () => void;
}

interface SpeechRecognitionEventLike {
  results: {
    length: number;
    [index: number]: {
      isFinal: boolean;
      0: { transcript: string };
    };
  };
}

interface SpeechRecognitionLike {
  lang: string;
  continuous: boolean;
  interimResults: boolean;
  onstart: (() => void) | null;
  onend: (() => void) | null;
  onerror: ((event: { error: string }) => void) | null;
  onresult: ((event: SpeechRecognitionEventLike) => void) | null;
  start: () => void;
  stop: () => void;
}

const QUICK_PHRASES_AR = [
  'شغل سبوتيفاي',
  'افتح يوتيوب',
  'اضبط التكييف على 20',
  'إبلاغ عن رادار',
  'سجل الرحلات',
  'اتصل بالمنزل',
  'الوضع النهاري',
  'أندرويد أوتو',
];

const QUICK_PHRASES_EN = [
  'Play Spotify',
  'Open YouTube',
  'Set climate to 20',
  'Report radar',
  'Trip history',
  'Call Home',
  'Toggle theme',
  'Open Android Auto',
];

export const VoiceCommandModal: React.FC<VoiceCommandModalProps> = ({
  open,
  lang,
  onExecuteCommand,
  onClose,
}) => {
  const [listening, setListening] = useState(false);
  const [transcript, setTranscript] = useState('');
  const [feedback, setFeedback] = useState<{ matched: boolean; reply: string } | null>(null);
  const [micUnsupported, setMicUnsupported] = useState(false);
  const recognitionRef = useRef<SpeechRecognitionLike | null>(null);

  const stopListening = useCallback(() => {
    try {
      recognitionRef.current?.stop();
    } catch {
      // Ignore stop errors if already idle
    }
    setListening(false);
  }, []);

  const runPhrase = useCallback(
    (phrase: string) => {
      setTranscript(phrase);
      const res = onExecuteCommand(phrase);
      setFeedback(res);
      if (res.matched) {
        window.setTimeout(() => {
          onClose();
        }, 1250);
      }
    },
    [onExecuteCommand, onClose]
  );

  const startListening = useCallback(() => {
    const win = window as unknown as {
      SpeechRecognition?: new () => SpeechRecognitionLike;
      webkitSpeechRecognition?: new () => SpeechRecognitionLike;
    };
    const SpeechRec = win.SpeechRecognition || win.webkitSpeechRecognition;

    if (!SpeechRec) {
      setMicUnsupported(true);
      setListening(false);
      return;
    }

    setMicUnsupported(false);
    setFeedback(null);
    setTranscript('');

    try {
      recognitionRef.current?.stop();
    } catch {
      // Ignore
    }

    const rec = new SpeechRec();
    rec.lang = lang === 'ar' ? 'ar-EG' : 'en-US';
    rec.continuous = false;
    rec.interimResults = true;

    rec.onstart = () => {
      setListening(true);
    };

    rec.onresult = (event) => {
      let latest = '';
      let isFinal = false;
      for (let i = 0; i < event.results.length; i += 1) {
        latest += event.results[i][0].transcript;
        if (event.results[i].isFinal) {
          isFinal = true;
        }
      }
      const cleaned = latest.trim();
      setTranscript(cleaned);
      if (isFinal && cleaned) {
        rec.stop();
        runPhrase(cleaned);
      }
    };

    rec.onerror = (ev) => {
      setListening(false);
      if (ev.error === 'not-allowed' || ev.error === 'service-not-allowed') {
        setFeedback({
          matched: false,
          reply:
            lang === 'ar'
              ? 'يرجى السماح بصلاحية الميكروفون أو اختر أمراً سريعاً أدناه'
              : 'Allow microphone permission or tap a quick voice command below',
        });
      }
    };

    rec.onend = () => {
      setListening(false);
    };

    recognitionRef.current = rec;
    try {
      rec.start();
    } catch {
      setListening(false);
    }
  }, [lang, runPhrase]);

  useEffect(() => {
    if (open) {
      setTranscript('');
      setFeedback(null);
      startListening();
    } else {
      stopListening();
    }
    return () => {
      stopListening();
    };
  }, [open, startListening, stopListening]);

  if (!open) return null;

  const quickPhrases = lang === 'ar' ? QUICK_PHRASES_AR : QUICK_PHRASES_EN;

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="voice-command-title"
      className="fixed inset-0 z-50 bg-black/72 backdrop-blur-md flex items-center justify-center p-4"
    >
      <div className="w-full max-w-xl rounded-[32px] liquid-glass shadow-2xl p-5 flex flex-col items-center gap-4 text-center relative overflow-hidden">
        {/* Header */}
        <div className="w-full flex items-center justify-between gap-2">
          <div className="flex items-center gap-2 text-start">
            <Volume2 className="w-5 h-5 text-sky-600 dark:text-cyan-400 shrink-0" />
            <div>
              <h2
                id="voice-command-title"
                className="text-base font-extrabold text-slate-900 dark:text-white leading-tight"
              >
                {lang === 'ar' ? 'الأوامر الصوتية · Proton Saga' : 'Hands-Free Voice Commands'}
              </h2>
              <p className="text-[11px] font-semibold text-slate-500 dark:text-slate-400">
                {listening
                  ? lang === 'ar'
                    ? 'أستمع الآن... تحدث بأمر القيادة'
                    : 'Listening... speak your command'
                  : lang === 'ar'
                  ? 'اضغط على الميكروفون أو اختر أمراً صوتياً'
                  : 'Tap the microphone or pick a quick command'}
              </p>
            </div>
          </div>

          <button
            type="button"
            onClick={() => {
              stopListening();
              onClose();
            }}
            aria-label="Close"
            className="w-10 h-10 rounded-full bg-slate-100 dark:bg-white/[0.08] hover:bg-slate-200 dark:hover:bg-white/[0.15] text-slate-700 dark:text-white flex items-center justify-center cursor-pointer"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Luminous CarPlay-Style Liquid Glass Voice Orb */}
        <button
          type="button"
          onClick={() => (listening ? stopListening() : startListening())}
          aria-label={listening ? 'Stop listening' : 'Start listening'}
          className={`relative w-24 h-24 rounded-full flex items-center justify-center transition-all duration-200 cursor-pointer active:scale-92 ${
            listening
              ? 'bg-gradient-to-br from-sky-400 via-cyan-500 to-indigo-600 text-white shadow-[0_0_40px_rgba(6,182,212,0.65)] ring-4 ring-cyan-300/45 scale-105'
              : 'bg-gradient-to-br from-slate-800 to-slate-950 dark:from-cyan-500/25 dark:to-sky-600/35 text-white border border-white/25 shadow-xl hover:scale-105'
          }`}
        >
          {listening ? <Mic className="w-10 h-10" /> : <MicOff className="w-9 h-9 text-cyan-300" />}
        </button>

        {/* Live Transcript & Command Result */}
        <div className="w-full min-h-[54px] rounded-2xl bg-slate-100/80 dark:bg-black/35 border border-slate-200/80 dark:border-white/[0.08] px-4 py-2.5 flex flex-col items-center justify-center gap-1">
          {transcript ? (
            <div className="text-base font-extrabold text-slate-900 dark:text-white">
              “{transcript}”
            </div>
          ) : (
            <div className="text-xs font-semibold text-slate-500 dark:text-slate-400">
              {micUnsupported
                ? lang === 'ar'
                  ? 'المتصفح الحالي لا يدعم الميكروفون المباشر — استخدم الأوامر السريعة أدناه (في تطبيق أندرويد يعمل SpeechRecognizer مباشرة)'
                  : 'Web microphone unavailable here — tap any quick command below (native Android uses SpeechRecognizer)'
                : lang === 'ar'
                ? 'قل مثلاً: «شغل سبوتيفاي» أو «اضبط التكييف على 20» أو «إبلاغ عن رادار»'
                : 'Try saying: "Play Spotify", "Set climate to 20", or "Report radar"'}
            </div>
          )}

          {feedback && (
            <div
              className={`inline-flex items-center gap-1.5 text-xs font-extrabold ${
                feedback.matched
                  ? 'text-emerald-600 dark:text-emerald-400'
                  : 'text-amber-600 dark:text-amber-400'
              }`}
            >
              {feedback.matched ? (
                <CheckCircle2 className="w-4 h-4 shrink-0" />
              ) : (
                <Sparkles className="w-4 h-4 shrink-0" />
              )}
              <span>{feedback.reply}</span>
            </div>
          )}
        </div>

        {/* One-Tap Voice Command Phrases */}
        <div className="w-full flex flex-wrap items-center justify-center gap-1.5">
          {quickPhrases.map((phrase) => (
            <button
              key={phrase}
              type="button"
              onClick={() => runPhrase(phrase)}
              className="min-h-[38px] px-3.5 rounded-full liquid-glass-tile text-xs font-extrabold text-slate-800 dark:text-slate-100 hover:text-sky-600 dark:hover:text-cyan-300 cursor-pointer active:scale-95 transition-transform"
            >
              {phrase}
            </button>
          ))}
        </div>
      </div>
    </div>
  );
};
