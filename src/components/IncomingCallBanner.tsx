import React, { useEffect, useState } from 'react';
import {
  Gauge,
  Mic,
  MicOff,
  Phone,
  PhoneIncoming,
  PhoneOff,
  ShieldCheck,
  Smartphone,
} from 'lucide-react';
import { AppLanguage, CallRoutingMode, IncomingCallState } from '../types/automotive';
import { Dictionary } from '../i18n/translations';

interface IncomingCallBannerProps {
  call: IncomingCallState | null;
  lang: AppLanguage;
  t: Dictionary;
  callRoute: CallRoutingMode;
  onChangeCallRoute: (route: CallRoutingMode) => void;
  onAnswer: (route: CallRoutingMode) => void;
  onDecline: () => void;
  onToggleMute: () => void;
}

export const IncomingCallBanner: React.FC<IncomingCallBannerProps> = ({
  call,
  lang,
  t,
  callRoute,
  onChangeCallRoute,
  onAnswer,
  onDecline,
  onToggleMute,
}) => {
  const [elapsedSec, setElapsedSec] = useState(0);

  useEffect(() => {
    if (!call || !call.active || call.status !== 'connected') {
      setElapsedSec(0);
      return;
    }
    const interval = window.setInterval(() => {
      setElapsedSec(Math.floor((Date.now() - call.startedAt) / 1000));
    }, 1000);
    return () => window.clearInterval(interval);
  }, [call]);

  if (!call || !call.active) return null;

  const mins = String(Math.floor(elapsedSec / 60)).padStart(2, '0');
  const secs = String(elapsedSec % 60).padStart(2, '0');

  return (
    <div className="fixed top-3 inset-x-4 z-50 flex justify-center pointer-events-none">
      <div
        role="alert"
        className="pointer-events-auto w-full max-w-3xl rounded-3xl bg-[#121722]/96 text-white border border-cyan-400/45 shadow-2xl shadow-black/65 px-4 py-3 flex flex-col gap-2.5 backdrop-blur-xl"
      >
        <div className="flex items-center justify-between gap-3">
          {/* Start: Caller Info */}
          <div className="flex items-center justify-start gap-3 min-w-0">
            <div
              className={`w-12 h-12 rounded-2xl flex items-center justify-center shrink-0 ${
                call.status === 'ringing'
                  ? 'bg-emerald-500/20 text-emerald-400 border border-emerald-400/40'
                  : 'bg-cyan-500/20 text-cyan-300 border border-cyan-400/40'
              }`}
            >
              {call.status === 'ringing' ? (
                <PhoneIncoming className="w-6 h-6" />
              ) : (
                <Phone className="w-6 h-6" />
              )}
            </div>
            <div className="min-w-0 text-start">
              <div className="text-xs font-bold text-cyan-300 flex items-center gap-2">
                <span>{call.status === 'ringing' ? t.call.incomingCall : t.call.activeCall}</span>
                {call.status === 'connected' && (
                  <span className="font-telemetry text-emerald-300 tabular-nums">
                    {mins}:{secs}
                  </span>
                )}
              </div>
              <div className="text-lg font-extrabold truncate leading-tight">{call.callerName}</div>
              <div className="text-xs font-telemetry text-slate-300" dir="ltr">
                {call.callerNumber}
              </div>
            </div>
          </div>

          {/* End: Large Automotive Touch Actions */}
          <div className="flex items-center justify-end gap-2 shrink-0">
            {call.status === 'ringing' ? (
              <>
                <button
                  type="button"
                  onClick={() => onAnswer(callRoute)}
                  className="min-h-[50px] px-5 rounded-2xl bg-emerald-500 hover:bg-emerald-400 text-slate-950 font-extrabold text-sm flex items-center gap-2 transition-transform active:scale-95 cursor-pointer whitespace-nowrap"
                >
                  <Phone className="w-5 h-5" />
                  <span>{t.call.answer}</span>
                </button>
                <button
                  type="button"
                  onClick={onDecline}
                  className="min-h-[50px] px-5 rounded-2xl bg-red-600 hover:bg-red-500 text-white font-extrabold text-sm flex items-center gap-2 transition-transform active:scale-95 cursor-pointer whitespace-nowrap"
                >
                  <PhoneOff className="w-5 h-5" />
                  <span>{t.call.decline}</span>
                </button>
              </>
            ) : (
              <>
                <button
                  type="button"
                  onClick={onToggleMute}
                  className={`min-h-[50px] px-4 rounded-2xl font-bold text-sm flex items-center gap-2 transition-transform active:scale-95 cursor-pointer whitespace-nowrap border ${
                    call.muted
                      ? 'bg-amber-500 text-slate-950 border-amber-400'
                      : 'bg-slate-800 hover:bg-slate-700 text-white border-slate-600'
                  }`}
                >
                  {call.muted ? <MicOff className="w-5 h-5" /> : <Mic className="w-5 h-5" />}
                  <span>{call.muted ? t.call.unmute : t.call.mute}</span>
                </button>
                <button
                  type="button"
                  onClick={onDecline}
                  className="min-h-[50px] px-5 rounded-2xl bg-red-600 hover:bg-red-500 text-white font-extrabold text-sm flex items-center gap-2 transition-transform active:scale-95 cursor-pointer whitespace-nowrap"
                >
                  <PhoneOff className="w-5 h-5" />
                  <span>{t.call.endCall}</span>
                </button>
              </>
            )}
          </div>
        </div>

        {/* Bottom Call Audio Route Switcher + Anti-Force-Close Keep-Alive Indicator */}
        <div className="pt-2 border-t border-white/10 flex flex-wrap items-center justify-between gap-2 text-xs">
          <div className="flex items-center gap-1.5 text-emerald-300 font-semibold">
            <ShieldCheck className="w-4 h-4 shrink-0" />
            <span>
              {lang === 'ar'
                ? 'حماية عدم إغلاق التطبيق مفعّلة · المكالمة في نافذة علوية'
                : 'Anti-Force-Close Keep-Alive Active · Non-Disruptive Overlay'}
            </span>
          </div>

          <div className="flex items-center gap-1 p-0.5 rounded-xl bg-white/[0.08]">
            <button
              type="button"
              onClick={() => onChangeCallRoute('dashboard')}
              className={`min-h-[34px] px-3 rounded-lg font-extrabold flex items-center gap-1.5 cursor-pointer transition-colors ${
                callRoute === 'dashboard'
                  ? 'bg-cyan-500 text-slate-950'
                  : 'text-slate-300 hover:text-white'
              }`}
            >
              <Gauge className="w-3.5 h-3.5" />
              <span>{lang === 'ar' ? 'لوحة القيادة' : 'Dashboard'}</span>
            </button>
            <button
              type="button"
              onClick={() => onChangeCallRoute('android_auto')}
              className={`min-h-[34px] px-3 rounded-lg font-extrabold flex items-center gap-1.5 cursor-pointer transition-colors ${
                callRoute === 'android_auto'
                  ? 'bg-cyan-500 text-slate-950'
                  : 'text-slate-300 hover:text-white'
              }`}
            >
              <Smartphone className="w-3.5 h-3.5" />
              <span>Android Auto</span>
            </button>
          </div>
        </div>
      </div>
    </div>
  );
};
