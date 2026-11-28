import React, { useState } from 'react';
import {
  Bluetooth,
  Cable,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Circle,
  ShieldCheck,
  Smartphone,
  Sparkles,
  Wrench,
  X,
} from 'lucide-react';
import { AppLanguage } from '../../types/automotive';
import { AndroidAutoIcon } from '../AppBrandIcons';

interface FirstSetupTutorialModalProps {
  open: boolean;
  lang: AppLanguage;
  onComplete: () => void;
  onOpenDiagnostics: () => void;
  onClose: () => void;
}

interface SetupStep {
  id: string;
  titleAr: string;
  titleEn: string;
  subtitleAr: string;
  subtitleEn: string;
  checksAr: string[];
  checksEn: string[];
  tipAr: string;
  tipEn: string;
  icon: React.ReactNode;
}

export const FirstSetupTutorialModal: React.FC<FirstSetupTutorialModalProps> = ({
  open,
  lang,
  onComplete,
  onOpenDiagnostics,
  onClose,
}) => {
  const [stepIndex, setStepIndex] = useState(0);
  const [checkedMap, setCheckedMap] = useState<Record<string, boolean>>({});

  if (!open) return null;

  const steps: SetupStep[] = [
    {
      id: 'step-cable',
      titleAr: '1. تجهيز الهاتف وكابل البيانات (USB)',
      titleEn: '1. Prepare Phone & Data USB Cable',
      subtitleAr:
        'تأكد من استخدام كابل USB أصلي يدعم نقل البيانات وليس كابل شحن فقط، واقرن البلوتوث مع شاشة Proton Saga.',
      subtitleEn:
        'Use a quality data-transfer USB cable (not charge-only) and pair phone Bluetooth with the Proton Saga head unit.',
      checksAr: [
        'استخدام كابل USB يدعم نقل البيانات (Android Auto / CarbitLink)',
        'تفعيل البلوتوث واقتران الهاتف مع «Proton Saga Audio» للمكالمات',
        'تثبيت تطبيق Proton Saga 2025 Cockpit على الهاتف أو الشاشة',
      ],
      checksEn: [
        'Use a data-capable USB cable plugged into the front Saga USB port',
        'Pair Bluetooth with "Proton Saga Audio" for hands-free calls & media',
        'Install Proton Saga 2025 Cockpit on your phone or Android head unit',
      ],
      tipAr:
        'أكثر سبب لفشل الربط الأول هو استخدام كابل شحن فقط — الكابل السليم يُظهر إشعار «نقل الملفات / Android Auto» فور التوصيل.',
      tipEn:
        'The #1 cause of first-time setup failure is a charge-only cable. A data cable immediately triggers the Android USB prompt.',
      icon: <Cable className="w-6 h-6 text-sky-600 dark:text-cyan-400" />,
    },
    {
      id: 'step-carbitlink',
      titleAr: '2. كيفية العرض على شاشة Proton Saga 2025 الأصلية',
      titleEn: '2. Projecting to the Factory Proton Saga 2025 Screen',
      subtitleAr:
        'شاشة بروتون ساجا الأصلية تستخدم بروتوكول CarbitLink المغلق — لذلك أبقِ CarbitLink لعرض الصورة على الشاشة ثم افتح تطبيقنا بداخله.',
      subtitleEn:
        'The factory Proton Saga screen uses CarbitLink’s proprietary USB mirroring protocol — keep CarbitLink for the video link and open our cockpit inside it.',
      checksAr: [
        'تأكد من تثبيت تطبيق CarbitLink / EasyConnection على الهاتف إذا كانت الشاشة أصلية',
        'وصّل كابل USB بمنفذ البيانات الأمامي في السيارة وافتح CarbitLink على الشاشة',
        'بعد ظهور شاشة الهاتف على شاشة السيارة، افتح «Proton Saga 2025 Cockpit» واضغط «فتح شاشة الداشبورد»',
      ],
      checksEn: [
        'Keep CarbitLink / EasyConnection installed on your phone for the stock Saga head unit',
        'Plug the data USB cable into the front Saga port and start CarbitLink mirroring',
        'Once mirrored to the car display, open Proton Saga 2025 Cockpit and tap Open Car Cockpit',
      ],
      tipAr:
        'ملاحظة تقنية: شاشة ساجا الأصلية لا تدعم Android Auto مباشرة بالـ USB إلا عبر جسر برمجي خاص ببروتوكول CarbitLink (مثل AA-Bridge) أو قطعة AI Box.',
      tipEn:
        'Technical note: the stock Saga screen only accepts CarbitLink’s proprietary wire protocol over USB (unless using an AI Box or dedicated CarbitLink bridge).',
      icon: <Smartphone className="w-6 h-6 text-amber-500" />,
    },
    {
      id: 'step-usb-select',
      titleAr: '3. واجهة الموبايل (SAGA LINK) مقابل شاشة السيارة',
      titleEn: '3. Phone Companion Mode vs. Car Cockpit Screen',
      subtitleAr:
        'عند فتح التطبيق على الهاتف يبدأ بواجهة الموبايل الرأسية (SERVER / CABLE / CAR)، وعند فتح الداشبورد يتحول للوضع الأفقي 7 بوصة.',
      subtitleEn:
        'On phones, the app starts in portrait SAGA DRIVE LINK mode (SERVER / CABLE / CAR), and switches to landscape 7" Cockpit when launching the car dashboard.',
      checksAr: [
        'مؤشر SERVER يتحقق فعلياً من خادم Android Auto على المنفذ 127.0.0.1:5277',
        'مؤشر CABLE يتحقق فعلياً من اتصال كابل USB Accessory بالسيارة',
        'إذا كنت تستخدم شاشة أندرويد خارجية أو AI Box، ثبّت الـ APK مباشرة عليها ليفتح الداشبورد تلقائياً',
      ],
      checksEn: [
        'SERVER indicator probes the local Android Auto Head Unit Server on 127.0.0.1:5277',
        'CABLE indicator checks Android UsbManager for a real attached car USB accessory',
        'On aftermarket Android head units or AI Boxes, install the APK directly on the head unit',
      ],
      tipAr:
        'يمكنك الضغط على «Send logs» من واجهة الموبايل لنسخ أو إرسال بيانات USB الدقيقة الخاصة بشاشة سيارتك.',
      tipEn:
        'Tap "Send logs" in Phone Companion mode to capture your car head unit’s exact USB Accessory manufacturer and model.',
      icon: <AndroidAutoIcon className="w-7 h-7" />,
    },
    {
      id: 'step-aa-perms',
      titleAr: '4. ربط Android Auto ومنح الصلاحيات الأساسية',
      titleEn: '4. Link Android Auto (HUR) & Grant Permissions',
      subtitleAr:
        'لربط Android Auto عبر Head Unit Reloaded وتفعيل الرد الصوتي للإشعارات ومنع إغلاق المكالمات.',
      subtitleEn:
        'Enable Head Unit Server for Android Auto projection and allow the permissions needed for voice replies and call overlay.',
      checksAr: [
        'في تطبيق Android Auto بالهاتف: اضغط 10 مرات على رقم الإصدار لتفعيل وضع المطور ← «تشغيل خادم الوحدة الرئيسية»',
        'منح صلاحيات: الموقع الدقيق (GPS)، البلوتوث، والميكروفون للأوامر الصوتية',
        'تفعيل «الوصول للإشعارات» (Notification Access) للرد الصوتي على واتساب والرسائل',
        'تفعيل «الظهور فوق التطبيقات» لتعمل المكالمات دون إغلاق لوحة القيادة',
      ],
      checksEn: [
        'In Android Auto settings: tap Version 10 times → Developer menu → Start Head Unit Server',
        'Allow Precise Location (GPS), Bluetooth, and Microphone permissions',
        'Enable Notification Access so incoming messages can be read aloud & voice-replied',
        'Allow Display Over Other Apps so incoming calls never force-close the cockpit',
      ],
      tipAr:
        'للاتصال اللاسلكي عبر Wi-Fi، شغّل نقطة اتصال الهاتف (Hotspot) واربط الشاشة بها ثم افتح Head Unit Reloaded ← Wi-Fi.',
      tipEn:
        'For Wireless Android Auto, connect the head unit to your phone hotspot and tap Wi-Fi inside Head Unit Reloaded.',
      icon: <ShieldCheck className="w-6 h-6 text-emerald-500" />,
    },
    {
      id: 'step-obd2',
      titleAr: '5. ربط محول OBD2 ELM327 وفحص الاتصال',
      titleEn: '5. Pair OBD2 ELM327 & Run Health Check',
      subtitleAr:
        'الخطوة الأخيرة لعرض السرعة الفعلية، دورات المحرك RPM، حرارة المحرك، استهلاك الوقود، وتحذير البطارية.',
      subtitleEn:
        'Final step to unlock live ECU speed, RPM, coolant temperature, instant fuel consumption, and low-battery warnings.',
      checksAr: [
        'ركّب محول ELM327 v1.5 في منفذ OBD2 أسفل عجلة القيادة في Proton Saga',
        'اقرن الهاتف بـ OBDII عبر البلوتوث (الرمز 1234 أو 0000)',
        'افتح الإعدادات داخل التطبيق ← اختر المحول ← عطّل وضع المحاكاة (Demo Mode)',
      ],
      checksEn: [
        'Plug ELM327 v1.5 adapter into the Proton Saga OBD2 port under the steering wheel',
        'Pair Bluetooth device "OBDII" (PIN 1234 or 0000)',
        'Open Settings in this app → select your ELM327 adapter → turn Demo Mode OFF',
      ],
      tipAr:
        'في حال انقطاع OBD2 أو الكابل في أي وقت، يقوم نظام الكشف التلقائي بتنبيهك وإصلاح الاتصال بضغطة واحدة.',
      tipEn:
        'If USB, OBD2, GPS, or permissions ever drop, the built-in Connection Auto-Detector alerts you with one-tap fixes.',
      icon: <Bluetooth className="w-6 h-6 text-sky-600 dark:text-cyan-400" />,
    },
  ];

  const currentStep = steps[stepIndex];
  const checks = lang === 'ar' ? currentStep.checksAr : currentStep.checksEn;
  const isLast = stepIndex === steps.length - 1;

  const toggleCheck = (key: string) => {
    setCheckedMap((prev) => ({ ...prev, [key]: !prev[key] }));
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="setup-tutorial-title"
      className="fixed inset-0 z-50 bg-black/75 backdrop-blur-md flex items-center justify-center p-3 sm:p-5"
    >
      <div className="w-full max-w-2xl max-h-[90vh] overflow-y-auto auto-scroll rounded-[30px] liquid-glass shadow-2xl p-5 flex flex-col gap-4">
        {/* Header */}
        <div className="flex items-start justify-between gap-3">
          <div className="flex items-center gap-3 text-start">
            <div className="w-12 h-12 rounded-2xl liquid-glass-tile flex items-center justify-center shrink-0">
              {currentStep.icon}
            </div>
            <div>
              <div className="text-xs font-extrabold text-sky-600 dark:text-cyan-400">
                {lang === 'ar'
                  ? `دليل الإعداد الأول · خطوة ${stepIndex + 1} من ${steps.length}`
                  : `First-Time Setup Guide · Step ${stepIndex + 1} of ${steps.length}`}
              </div>
              <h2
                id="setup-tutorial-title"
                className="text-base sm:text-lg font-extrabold text-slate-900 dark:text-white mt-0.5"
              >
                {lang === 'ar' ? currentStep.titleAr : currentStep.titleEn}
              </h2>
            </div>
          </div>

          <button
            type="button"
            onClick={onClose}
            aria-label={lang === 'ar' ? 'إغلاق' : 'Close'}
            className="min-h-[44px] min-w-[44px] rounded-full bg-slate-200/80 dark:bg-white/[0.08] text-slate-700 dark:text-slate-200 flex items-center justify-center cursor-pointer"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Step Progress Indicators */}
        <div className="grid grid-cols-5 gap-1.5">
          {steps.map((st, idx) => (
            <button
              key={st.id}
              type="button"
              onClick={() => setStepIndex(idx)}
              aria-label={`Step ${idx + 1}`}
              className={`h-2 rounded-full transition-all cursor-pointer ${
                idx <= stepIndex
                  ? 'bg-sky-600 dark:bg-cyan-400'
                  : 'bg-slate-300/70 dark:bg-white/[0.12]'
              }`}
            />
          ))}
        </div>

        {/* Subtitle */}
        <p className="text-sm font-semibold text-slate-700 dark:text-slate-200 leading-relaxed text-start">
          {lang === 'ar' ? currentStep.subtitleAr : currentStep.subtitleEn}
        </p>

        {/* Interactive Checklist */}
        <div className="flex flex-col gap-2">
          {checks.map((itemText, idx) => {
            const key = `${currentStep.id}-${idx}`;
            const checked = Boolean(checkedMap[key]);
            return (
              <button
                key={key}
                type="button"
                onClick={() => toggleCheck(key)}
                className={`min-h-[52px] px-3.5 py-2.5 rounded-2xl text-start flex items-center gap-3 border transition-colors cursor-pointer ${
                  checked
                    ? 'bg-emerald-500/12 border-emerald-500/45 text-slate-900 dark:text-white'
                    : 'bg-white/65 dark:bg-white/[0.04] border-slate-200 dark:border-white/[0.1] text-slate-800 dark:text-slate-200 hover:bg-white/90 dark:hover:bg-white/[0.08]'
                }`}
              >
                {checked ? (
                  <CheckCircle2 className="w-5 h-5 text-emerald-500 shrink-0" />
                ) : (
                  <Circle className="w-5 h-5 text-slate-400 dark:text-slate-500 shrink-0" />
                )}
                <span className="text-xs sm:text-sm font-bold leading-snug">{itemText}</span>
              </button>
            );
          })}
        </div>

        {/* Helpful Tip Box */}
        <div className="p-3.5 rounded-2xl bg-sky-500/10 dark:bg-cyan-500/10 border border-sky-500/25 dark:border-cyan-400/25 text-start flex items-start gap-2.5">
          <Sparkles className="w-4 h-4 text-sky-600 dark:text-cyan-400 shrink-0 mt-0.5" />
          <p className="text-xs font-semibold text-slate-700 dark:text-slate-200 leading-relaxed">
            {lang === 'ar' ? currentStep.tipAr : currentStep.tipEn}
          </p>
        </div>

        {/* Footer Navigation */}
        <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
          <button
            type="button"
            onClick={() => setStepIndex((i) => Math.max(0, i - 1))}
            disabled={stepIndex === 0}
            className="min-h-[48px] px-4 rounded-2xl bg-slate-200/80 dark:bg-white/[0.08] disabled:opacity-40 text-slate-800 dark:text-white font-extrabold text-sm flex items-center gap-1.5 cursor-pointer"
          >
            {lang === 'ar' ? (
              <ChevronRight className="w-4 h-4" />
            ) : (
              <ChevronLeft className="w-4 h-4" />
            )}
            <span>{lang === 'ar' ? 'السابق' : 'Previous'}</span>
          </button>

          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={onOpenDiagnostics}
              className="min-h-[48px] px-4 rounded-2xl bg-amber-500/15 text-amber-700 dark:text-amber-300 border border-amber-500/35 font-extrabold text-xs sm:text-sm flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
            >
              <Wrench className="w-4 h-4 shrink-0" />
              <span>{lang === 'ar' ? 'فحص الاتصال الآن' : 'Run Connection Check'}</span>
            </button>

            {isLast ? (
              <button
                type="button"
                onClick={onComplete}
                className="min-h-[48px] px-5 rounded-2xl bg-emerald-600 hover:bg-emerald-500 text-white font-extrabold text-sm flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
              >
                <CheckCircle2 className="w-4 h-4 shrink-0" />
                <span>{lang === 'ar' ? 'إنهاء الإعداد' : 'Finish Setup'}</span>
              </button>
            ) : (
              <button
                type="button"
                onClick={() => setStepIndex((i) => Math.min(steps.length - 1, i + 1))}
                className="min-h-[48px] px-5 rounded-2xl bg-sky-600 dark:bg-cyan-500 hover:brightness-110 text-white dark:text-[#041018] font-extrabold text-sm flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
              >
                <span>{lang === 'ar' ? 'الخطوة التالية' : 'Next Step'}</span>
                {lang === 'ar' ? (
                  <ChevronLeft className="w-4 h-4" />
                ) : (
                  <ChevronRight className="w-4 h-4" />
                )}
              </button>
            )}
          </div>
        </div>
      </div>
    </div>
  );
};
