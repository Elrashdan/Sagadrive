import React, { useState } from 'react';
import { BookOpen, Cable, CheckCircle2, Settings, ShieldCheck, Smartphone, Wifi, Wrench, X } from 'lucide-react';
import { AppLanguage } from '../../types/automotive';
import { Dictionary } from '../../i18n/translations';
import { AndroidAutoIcon } from '../AppBrandIcons';

interface AndroidAutoModalProps {
  open: boolean;
  lang: AppLanguage;
  t: Dictionary;
  onClose: () => void;
  onLaunch: (label: string) => void;
  onOpenTutorial: () => void;
  onOpenDiagnostics: () => void;
  onOpenPhoneCompanion: () => void;
}

export const AndroidAutoModal: React.FC<AndroidAutoModalProps> = ({
  open,
  lang,
  t,
  onClose,
  onLaunch,
  onOpenTutorial,
  onOpenDiagnostics,
  onOpenPhoneCompanion,
}) => {
  const [mode, setMode] = useState<'android_auto' | 'carbitlink'>('carbitlink');

  if (!open) return null;

  const carbitStepsAr = [
    'شاشة Proton Saga 2025 الأصلية تعتمد على بروتوكول CarbitLink المغلق لعرض الصورة عبر USB، لذلك لا يستطيع أي تطبيق هاتف إرسال الفيديو للشاشة الأصلية بدون CarbitLink أو جهاز AI Box.',
    'لعرض لوحة القيادة على شاشة السيارة الأصلية: وصّل الهاتف بكابل بيانات USB، شغّل CarbitLink على الشاشة والهاتف لبدء العرض، ثم افتح «Proton Saga 2025 Cockpit» بالوضع الأفقي.',
    'على شاشة الهاتف يمكنك التبديل إلى «واجهة الموبايل (SAGA DRIVE LINK)» لمتابعة حالة SERVER (5277) و CABLE و CAR وإرسال سجلات الاتصال.',
    'إذا كانت لديك شاشة أندرويد خارجية أو AI Box، ثبّت ملف APK مباشرة على شاشة السيارة لتعمل لوحة القيادة مباشرة بدون CarbitLink.',
  ];

  const carbitStepsEn = [
    'The factory Proton Saga 2025 7" head unit uses CarbitLink’s proprietary USB mirroring protocol — a standard phone APK cannot project video directly over USB without CarbitLink mirroring or an Android AI Box.',
    'To display the cockpit on the factory Saga screen: connect a data USB cable, start CarbitLink mirroring, then open Proton Saga 2025 Cockpit in landscape.',
    'On your phone, switch to the "SAGA DRIVE LINK Phone View" to monitor live SERVER (port 5277), CABLE (USB AOA), and CAR status or share USB diagnostic logs.',
    'On an aftermarket Android head unit or Carlinkit AI Box, install the APK directly on the car screen for native standalone launch.',
  ];

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="aa-modal-title"
      className="fixed inset-0 z-50 bg-black/72 backdrop-blur-md flex items-center justify-center p-4"
    >
      <div className="w-full max-w-2xl max-h-[90vh] overflow-y-auto auto-scroll rounded-[30px] liquid-glass shadow-2xl p-5 flex flex-col gap-4">
        {/* Header */}
        <div className="flex items-start justify-between gap-3">
          <div className="flex items-center gap-3 text-start">
            <div className="w-12 h-12 rounded-2xl liquid-glass-tile flex items-center justify-center shrink-0">
              <AndroidAutoIcon className="w-10 h-10" />
            </div>
            <div>
              <h2 id="aa-modal-title" className="text-lg font-extrabold text-slate-900 dark:text-white">
                {lang === 'ar'
                  ? 'ربط شاشة السيارة · SAGA LINK و CarbitLink'
                  : 'Head Unit Projection · SAGA LINK & CarbitLink'}
              </h2>
              <p className="text-xs font-semibold text-slate-500 dark:text-slate-400 mt-0.5">
                {t.androidAuto.subtitle}
              </p>
            </div>
          </div>

          <button
            type="button"
            onClick={onClose}
            aria-label={t.androidAuto.close}
            className="min-h-[44px] min-w-[44px] rounded-full bg-slate-100 dark:bg-white/[0.08] hover:bg-slate-200 dark:hover:bg-white/[0.15] text-slate-700 dark:text-slate-200 flex items-center justify-center cursor-pointer"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Guided Setup Tutorial, Phone Link View & Auto-Diagnostics Bar */}
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
          <button
            type="button"
            onClick={onOpenPhoneCompanion}
            className="min-h-[46px] px-3 rounded-2xl bg-teal-500/15 hover:bg-teal-500/25 border border-teal-400/40 text-teal-800 dark:text-teal-300 font-extrabold text-xs flex items-center justify-center gap-1.5 cursor-pointer"
          >
            <Smartphone className="w-4 h-4 shrink-0" />
            <span>
              {lang === 'ar' ? 'واجهة الموبايل (SAGA LINK)' : 'Phone Link View'}
            </span>
          </button>

          <button
            type="button"
            onClick={onOpenTutorial}
            className="min-h-[46px] px-3 rounded-2xl bg-sky-600/12 dark:bg-cyan-500/15 hover:bg-sky-600/20 dark:hover:bg-cyan-500/25 border border-sky-500/30 dark:border-cyan-400/35 text-sky-800 dark:text-cyan-200 font-extrabold text-xs flex items-center justify-center gap-1.5 cursor-pointer"
          >
            <BookOpen className="w-4 h-4 shrink-0" />
            <span>
              {lang === 'ar' ? 'شرح الإعداد خطوة بخطوة' : 'Setup Tutorial'}
            </span>
          </button>

          <button
            type="button"
            onClick={onOpenDiagnostics}
            className="min-h-[46px] px-3 rounded-2xl bg-amber-500/12 hover:bg-amber-500/20 border border-amber-500/35 text-amber-800 dark:text-amber-300 font-extrabold text-xs flex items-center justify-center gap-1.5 cursor-pointer"
          >
            <Wrench className="w-4 h-4 shrink-0" />
            <span>
              {lang === 'ar' ? 'فحص الاتصال التلقائي' : 'Auto-Diagnostics'}
            </span>
          </button>
        </div>

        {/* Mode Switcher: CarbitLink EasyConnection vs Android Auto */}
        <div className="grid grid-cols-2 gap-1.5 p-1 rounded-2xl bg-slate-200/70 dark:bg-black/35">
          <button
            type="button"
            onClick={() => setMode('carbitlink')}
            className={`min-h-[44px] px-3 rounded-xl text-xs sm:text-sm font-extrabold flex items-center justify-center gap-2 cursor-pointer transition-colors ${
              mode === 'carbitlink'
                ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018] shadow'
                : 'text-slate-600 dark:text-slate-300'
            }`}
          >
            <Cable className="w-4 h-4 shrink-0" />
            <span>CarbitLink / EasyConnection</span>
          </button>

          <button
            type="button"
            onClick={() => setMode('android_auto')}
            className={`min-h-[44px] px-3 rounded-xl text-xs sm:text-sm font-extrabold flex items-center justify-center gap-2 cursor-pointer transition-colors ${
              mode === 'android_auto'
                ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018] shadow'
                : 'text-slate-600 dark:text-slate-300'
            }`}
          >
            <Smartphone className="w-4 h-4 shrink-0" />
            <span>Android Auto (HUR)</span>
          </button>
        </div>

        {mode === 'carbitlink' ? (
          <>
            {/* CarbitLink / EasyConnection Mapped Packages & Compatibility */}
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
              <div className="p-3.5 rounded-2xl bg-white/65 dark:bg-white/[0.05] border border-cyan-500/35 text-start">
                <div className="flex items-center gap-2 text-sm font-extrabold text-sky-700 dark:text-cyan-300">
                  <CheckCircle2 className="w-4 h-4 shrink-0" />
                  <span>{lang === 'ar' ? 'ربط EasyConnection المباشر' : 'CarbitLink Package Bridge'}</span>
                </div>
                <p className="text-xs font-semibold text-slate-600 dark:text-slate-300 mt-1.5 leading-relaxed">
                  {lang === 'ar'
                    ? 'يدعم الحزم الرسمية: net.easyconn و com.carbitlink.easyconnection و net.easyconn.carman.neutral.pad للشاشات 7 بوصة.'
                    : 'Mapped to official packages: net.easyconn, com.carbitlink.easyconnection, and net.easyconn.carman.neutral.pad for 7" head units.'}
                </p>
              </div>

              <div className="p-3.5 rounded-2xl bg-white/65 dark:bg-white/[0.05] border border-emerald-500/35 text-start">
                <div className="flex items-center gap-2 text-sm font-extrabold text-emerald-700 dark:text-emerald-300">
                  <ShieldCheck className="w-4 h-4 shrink-0" />
                  <span>{lang === 'ar' ? 'توافق شاشة Proton Saga 2025' : 'Proton Saga 7" Projection Ready'}</span>
                </div>
                <p className="text-xs font-semibold text-slate-600 dark:text-slate-300 mt-1.5 leading-relaxed">
                  {lang === 'ar'
                    ? 'عرض أفقي ثابت، إبقاء الشاشة مضاءة (WAKE_LOCK)، وعدم إغلاق التطبيق عند تغيير مقاس العرض عبر USB أو Wi-Fi.'
                    : 'Forced immersive landscape, WAKE_LOCK screen keep-on, and resizeableActivity configChanges prevent restarts on USB/Wi-Fi connect.'}
                </p>
              </div>
            </div>

            {/* CarbitLink Setup Steps */}
            <div className="p-4 rounded-2xl bg-slate-100/80 dark:bg-black/30 border border-slate-200 dark:border-white/[0.08] text-start">
              <div className="flex items-center gap-2 text-sm font-extrabold text-slate-900 dark:text-white mb-2">
                <Wifi className="w-4 h-4 text-sky-600 dark:text-cyan-400 shrink-0" />
                <span>
                  {lang === 'ar'
                    ? 'خطوات تشغيل التطبيق عبر CarbitLink EasyConnection'
                    : 'How to Run via CarbitLink EasyConnection'}
                </span>
              </div>
              <ol className="space-y-1.5 text-xs font-semibold text-slate-700 dark:text-slate-300 list-decimal list-inside leading-relaxed">
                {(lang === 'ar' ? carbitStepsAr : carbitStepsEn).map((step, i) => (
                  <li key={i}>{step}</li>
                ))}
              </ol>
            </div>

            {/* CarbitLink Action Buttons */}
            <div className="flex flex-col sm:flex-row items-stretch sm:items-center gap-2.5 pt-1">
              <button
                type="button"
                onClick={() => onLaunch('net.easyconn')}
                className="flex-1 min-h-[52px] px-5 rounded-2xl bg-gradient-to-r from-sky-600 to-cyan-500 text-white dark:text-[#041018] font-extrabold text-sm flex items-center justify-center gap-2 cursor-pointer active:scale-[0.98]"
              >
                <Cable className="w-5 h-5 shrink-0" />
                <span>
                  {lang === 'ar' ? 'تشغيل CarbitLink EasyConnection' : 'Launch CarbitLink EasyConnection'}
                </span>
              </button>

              <button
                type="button"
                onClick={() => onLaunch('com.carbitlink.easyconnection')}
                className="min-h-[52px] px-5 rounded-2xl bg-slate-200 dark:bg-white/[0.1] hover:bg-slate-300 dark:hover:bg-white/[0.16] text-slate-900 dark:text-white font-extrabold text-sm flex items-center justify-center gap-2 cursor-pointer active:scale-[0.98]"
              >
                <Wifi className="w-4 h-4 shrink-0" />
                <span>{lang === 'ar' ? 'النسخة اللاسلكية' : 'Wireless CarbitLink'}</span>
              </button>
            </div>
          </>
        ) : (
          <>
            {/* Android Auto Priority Package Checks */}
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
              <div className="p-3.5 rounded-2xl bg-white/65 dark:bg-white/[0.05] border border-cyan-500/35 text-start">
                <div className="flex items-center gap-2 text-sm font-extrabold text-sky-700 dark:text-cyan-300">
                  <CheckCircle2 className="w-4 h-4 shrink-0" />
                  <span>{t.androidAuto.hurTitle}</span>
                </div>
                <p className="text-xs font-semibold text-slate-600 dark:text-slate-300 mt-1.5 leading-relaxed">
                  {t.androidAuto.hurDesc}
                </p>
              </div>

              <div className="p-3.5 rounded-2xl bg-white/65 dark:bg-white/[0.05] border border-slate-200 dark:border-white/[0.08] text-start">
                <div className="flex items-center gap-2 text-sm font-extrabold text-slate-800 dark:text-slate-200">
                  <CheckCircle2 className="w-4 h-4 text-emerald-500 shrink-0" />
                  <span>{t.androidAuto.aaTitle}</span>
                </div>
                <p className="text-xs font-semibold text-slate-600 dark:text-slate-300 mt-1.5 leading-relaxed">
                  {t.androidAuto.aaDesc}
                </p>
              </div>
            </div>

            {/* Head Unit Server Setup Guide */}
            <div className="p-4 rounded-2xl bg-slate-100/80 dark:bg-black/30 border border-slate-200 dark:border-white/[0.08] text-start">
              <div className="text-sm font-extrabold text-slate-900 dark:text-white mb-2">
                {t.androidAuto.guideTitle}
              </div>
              <ol className="space-y-1.5 text-xs font-semibold text-slate-700 dark:text-slate-300 list-decimal list-inside leading-relaxed">
                {t.androidAuto.guideSteps.map((step, i) => (
                  <li key={i}>{step}</li>
                ))}
              </ol>
            </div>

            {/* Action Buttons */}
            <div className="flex flex-col sm:flex-row items-stretch sm:items-center gap-2.5 pt-1">
              <button
                type="button"
                onClick={() => onLaunch('gb.xxy.hr')}
                className="flex-1 min-h-[52px] px-5 rounded-2xl bg-gradient-to-r from-sky-600 to-cyan-500 text-white dark:text-[#041018] font-extrabold text-sm flex items-center justify-center gap-2 cursor-pointer active:scale-[0.98]"
              >
                <Smartphone className="w-5 h-5 shrink-0" />
                <span>{t.androidAuto.launchHur}</span>
              </button>

              <button
                type="button"
                onClick={() => onLaunch('com.google.android.projection.gearhead')}
                className="min-h-[52px] px-5 rounded-2xl bg-slate-200 dark:bg-white/[0.1] hover:bg-slate-300 dark:hover:bg-white/[0.16] text-slate-900 dark:text-white font-extrabold text-sm flex items-center justify-center gap-2 cursor-pointer active:scale-[0.98]"
              >
                <Settings className="w-4 h-4 shrink-0" />
                <span>{t.androidAuto.openSettings}</span>
              </button>
            </div>
          </>
        )}
      </div>
    </div>
  );
};
