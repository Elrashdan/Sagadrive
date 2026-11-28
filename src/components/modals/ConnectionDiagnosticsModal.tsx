import React from 'react';
import {
  Activity,
  AlertTriangle,
  Bluetooth,
  BookOpen,
  Cable,
  CheckCircle2,
  Navigation,
  RefreshCw,
  ShieldCheck,
  Wifi,
  Wrench,
  X,
} from 'lucide-react';
import {
  AppLanguage,
  CarLinkState,
  ConnectionIssue,
  DiagnosticChannel,
  GpsPosition,
  ObdConnectionState,
  PermissionItem,
} from '../../types/automotive';

interface ConnectionDiagnosticsModalProps {
  open: boolean;
  lang: AppLanguage;
  issues: ConnectionIssue[];
  carLinkState: CarLinkState;
  obdState: ObdConnectionState;
  demoMode: boolean;
  gps: GpsPosition;
  online: boolean;
  permissions: PermissionItem[];
  onFixIssue: (issue: ConnectionIssue) => void;
  onSimulateFault: (fault: 'carbitlink_conflict' | 'cable_charge_only' | 'obd_drop' | 'clear') => void;
  onOpenTutorial: () => void;
  onClose: () => void;
}

export const ConnectionDiagnosticsModal: React.FC<ConnectionDiagnosticsModalProps> = ({
  open,
  lang,
  issues,
  carLinkState,
  obdState,
  demoMode,
  gps,
  online,
  permissions,
  onFixIssue,
  onSimulateFault,
  onOpenTutorial,
  onClose,
}) => {
  if (!open) return null;

  const missingPermsCount = permissions.filter((p) => !p.granted).length;

  const channels: {
    id: DiagnosticChannel;
    labelAr: string;
    labelEn: string;
    statusAr: string;
    statusEn: string;
    ok: boolean;
    icon: React.ReactNode;
  }[] = [
    {
      id: 'usb_link',
      labelAr: 'ربط USB / Android Auto',
      labelEn: 'USB / Android Auto Link',
      statusAr:
        carLinkState === 'connected_usb'
          ? 'متصل (USB AOA)'
          : carLinkState === 'connected_wireless'
          ? 'متصل (Wi-Fi)'
          : carLinkState === 'carbitlink_conflict'
          ? 'تعارض CarbitLink'
          : carLinkState === 'cable_charge_only'
          ? 'كابل شحن فقط'
          : 'غير متصل',
      statusEn:
        carLinkState === 'connected_usb'
          ? 'Connected (USB AOA)'
          : carLinkState === 'connected_wireless'
          ? 'Connected (Wi-Fi)'
          : carLinkState === 'carbitlink_conflict'
          ? 'CarbitLink Conflict'
          : carLinkState === 'cable_charge_only'
          ? 'Charge-Only Cable'
          : 'Disconnected',
      ok: carLinkState === 'connected_usb' || carLinkState === 'connected_wireless',
      icon: <Cable className="w-4 h-4 shrink-0" />,
    },
    {
      id: 'obd2',
      labelAr: 'محول OBD2 ELM327',
      labelEn: 'OBD2 ELM327 Adapter',
      statusAr: demoMode
        ? 'وضع المحاكاة'
        : obdState === 'connected'
        ? 'متصل (SPP)'
        : obdState === 'connecting'
        ? 'جاري الاتصال'
        : 'مفصول',
      statusEn: demoMode
        ? 'Demo Mode'
        : obdState === 'connected'
        ? 'Connected (SPP)'
        : obdState === 'connecting'
        ? 'Connecting'
        : 'Disconnected',
      ok: demoMode || obdState === 'connected',
      icon: <Bluetooth className="w-4 h-4 shrink-0" />,
    },
    {
      id: 'gps',
      labelAr: 'إشارة GPS',
      labelEn: 'GPS Satellite Lock',
      statusAr: gps.locked ? `مستقر (±${gps.accuracyMeters}م)` : 'إشارة مفقودة',
      statusEn: gps.locked ? `Locked (±${gps.accuracyMeters}m)` : 'Signal Lost',
      ok: gps.locked && gps.accuracyMeters <= 60,
      icon: <Navigation className="w-4 h-4 shrink-0" />,
    },
    {
      id: 'network',
      labelAr: 'الإنترنت والخرائط',
      labelEn: 'Internet & Overpass',
      statusAr: online ? 'متصل' : 'وضع غير متصل',
      statusEn: online ? 'Online' : 'Offline Cache',
      ok: online,
      icon: <Wifi className="w-4 h-4 shrink-0" />,
    },
    {
      id: 'permissions',
      labelAr: 'صلاحيات أندرويد',
      labelEn: 'Android Permissions',
      statusAr:
        missingPermsCount === 0
          ? 'مكتملة'
          : `ناقص ${missingPermsCount}`,
      statusEn:
        missingPermsCount === 0
          ? 'All Granted'
          : `${missingPermsCount} Missing`,
      ok: missingPermsCount === 0,
      icon: <ShieldCheck className="w-4 h-4 shrink-0" />,
    },
  ];

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="diag-modal-title"
      className="fixed inset-0 z-50 bg-black/75 backdrop-blur-md flex items-center justify-center p-3 sm:p-5"
    >
      <div className="w-full max-w-3xl max-h-[90vh] overflow-y-auto auto-scroll rounded-[30px] liquid-glass shadow-2xl p-5 flex flex-col gap-4">
        {/* Header */}
        <div className="flex items-start justify-between gap-3">
          <div className="flex items-center gap-3 text-start">
            <div
              className={`w-12 h-12 rounded-2xl flex items-center justify-center shrink-0 ${
                issues.length > 0
                  ? 'bg-amber-500/20 text-amber-600 dark:text-amber-400'
                  : 'bg-emerald-500/20 text-emerald-600 dark:text-emerald-400'
              }`}
            >
              {issues.length > 0 ? (
                <AlertTriangle className="w-6 h-6" />
              ) : (
                <Activity className="w-6 h-6" />
              )}
            </div>
            <div>
              <h2
                id="diag-modal-title"
                className="text-base sm:text-lg font-extrabold text-slate-900 dark:text-white"
              >
                {lang === 'ar'
                  ? 'الكشف التلقائي لمشاكل الاتصال والإصلاح'
                  : 'Auto-Detection & Connection Self-Heal'}
              </h2>
              <p className="text-xs font-semibold text-slate-500 dark:text-slate-400 mt-0.5">
                {issues.length === 0
                  ? lang === 'ar'
                    ? 'جميع قنوات Proton Saga 2025 (USB، OBD2، GPS، الصلاحيات) تعمل بكفاءة'
                    : 'All Proton Saga 2025 channels (USB, OBD2, GPS, Permissions) are healthy'
                  : lang === 'ar'
                  ? `تم اكتشاف ${issues.length} مشكلة اتصال تلقائياً مع حلول فورية بضغطة واحدة`
                  : `Auto-detected ${issues.length} connection issue(s) with one-tap repair`}
              </p>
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

        {/* 5 Live Channel Health Cards */}
        <div className="grid grid-cols-2 sm:grid-cols-5 gap-2">
          {channels.map((ch) => (
            <div
              key={ch.id}
              className={`p-3 rounded-2xl border text-start flex flex-col gap-1.5 ${
                ch.ok
                  ? 'bg-emerald-500/10 border-emerald-500/30 text-emerald-700 dark:text-emerald-300'
                  : 'bg-amber-500/12 border-amber-500/40 text-amber-700 dark:text-amber-300'
              }`}
            >
              <div className="flex items-center justify-between gap-1">
                {ch.icon}
                {ch.ok ? (
                  <CheckCircle2 className="w-4 h-4 shrink-0" />
                ) : (
                  <AlertTriangle className="w-4 h-4 shrink-0" />
                )}
              </div>
              <div className="text-xs font-extrabold text-slate-900 dark:text-white leading-tight">
                {lang === 'ar' ? ch.labelAr : ch.labelEn}
              </div>
              <div className="text-[11px] font-bold">
                {lang === 'ar' ? ch.statusAr : ch.statusEn}
              </div>
            </div>
          ))}
        </div>

        {/* Detected Issues List OR Healthy Confirmation */}
        {issues.length > 0 ? (
          <div className="flex flex-col gap-2.5">
            {issues.map((issue) => (
              <div
                key={issue.id}
                className={`p-4 rounded-2xl border flex flex-col sm:flex-row sm:items-center justify-between gap-3 text-start ${
                  issue.severity === 'critical'
                    ? 'bg-red-500/10 border-red-500/40'
                    : 'bg-amber-500/10 border-amber-500/35'
                }`}
              >
                <div className="min-w-0 flex-1">
                  <div className="flex items-center gap-2 text-sm font-extrabold text-slate-900 dark:text-white">
                    <AlertTriangle
                      className={`w-4 h-4 shrink-0 ${
                        issue.severity === 'critical' ? 'text-red-500' : 'text-amber-500'
                      }`}
                    />
                    <span>{lang === 'ar' ? issue.titleAr : issue.titleEn}</span>
                  </div>
                  <p className="text-xs font-semibold text-slate-600 dark:text-slate-300 mt-1 leading-relaxed">
                    {lang === 'ar' ? issue.causeAr : issue.causeEn}
                  </p>
                </div>

                <button
                  type="button"
                  onClick={() => onFixIssue(issue)}
                  className="min-h-[44px] px-4 rounded-xl bg-sky-600 dark:bg-cyan-500 hover:brightness-110 text-white dark:text-[#041018] font-extrabold text-xs flex items-center justify-center gap-1.5 shrink-0 cursor-pointer whitespace-nowrap"
                >
                  <Wrench className="w-4 h-4 shrink-0" />
                  <span>{lang === 'ar' ? issue.fixLabelAr : issue.fixLabelEn}</span>
                </button>
              </div>
            ))}
          </div>
        ) : (
          <div className="p-4 rounded-2xl bg-emerald-500/10 border border-emerald-500/30 flex items-center gap-3 text-start">
            <CheckCircle2 className="w-6 h-6 text-emerald-500 shrink-0" />
            <div>
              <div className="text-sm font-extrabold text-slate-900 dark:text-white">
                {lang === 'ar'
                  ? 'لا توجد مشاكل اتصال حالياً'
                  : 'No Connection Issues Detected'}
              </div>
              <p className="text-xs font-semibold text-slate-600 dark:text-slate-300 mt-0.5">
                {lang === 'ar'
                  ? 'المراقب التلقائي يفحص الكابل و OBD2 و GPS والصلاحيات باستمرار في الخلفية.'
                  : 'The background watchdog continuously checks USB AOA, OBD2 ELM327, GPS, and Android permissions.'}
              </p>
            </div>
          </div>
        )}

        {/* Interactive Fault Simulation Bar (for testing auto-detection) + Setup Guide Link */}
        <div className="pt-3 border-t border-slate-200/70 dark:border-white/[0.1] flex flex-col sm:flex-row sm:items-center justify-between gap-2.5">
          <div className="flex flex-wrap items-center gap-1.5">
            <span className="text-xs font-bold text-slate-500 dark:text-slate-400 me-1">
              {lang === 'ar' ? 'اختبار الكشف التلقائي:' : 'Test Auto-Detection:'}
            </span>
            <button
              type="button"
              onClick={() => onSimulateFault('carbitlink_conflict')}
              className="min-h-[36px] px-2.5 rounded-lg bg-slate-200/80 dark:bg-white/[0.08] hover:bg-amber-500/20 text-xs font-bold text-slate-700 dark:text-slate-200 cursor-pointer"
            >
              {lang === 'ar' ? 'تعارض CarbitLink' : 'CarbitLink Conflict'}
            </button>
            <button
              type="button"
              onClick={() => onSimulateFault('cable_charge_only')}
              className="min-h-[36px] px-2.5 rounded-lg bg-slate-200/80 dark:bg-white/[0.08] hover:bg-red-500/20 text-xs font-bold text-slate-700 dark:text-slate-200 cursor-pointer"
            >
              {lang === 'ar' ? 'كابل شحن فقط' : 'Charge-Only USB'}
            </button>
            <button
              type="button"
              onClick={() => onSimulateFault('obd_drop')}
              className="min-h-[36px] px-2.5 rounded-lg bg-slate-200/80 dark:bg-white/[0.08] hover:bg-amber-500/20 text-xs font-bold text-slate-700 dark:text-slate-200 cursor-pointer"
            >
              {lang === 'ar' ? 'انقطاع OBD2' : 'OBD2 Drop'}
            </button>
            {issues.length > 0 && (
              <button
                type="button"
                onClick={() => onSimulateFault('clear')}
                className="min-h-[36px] px-2.5 rounded-lg bg-emerald-500/15 text-emerald-700 dark:text-emerald-300 text-xs font-extrabold flex items-center gap-1 cursor-pointer"
              >
                <RefreshCw className="w-3.5 h-3.5" />
                <span>{lang === 'ar' ? 'إصلاح الكل' : 'Restore All'}</span>
              </button>
            )}
          </div>

          <button
            type="button"
            onClick={onOpenTutorial}
            className="min-h-[42px] px-4 rounded-xl bg-slate-900 dark:bg-white/[0.1] hover:bg-slate-800 dark:hover:bg-white/[0.16] text-white font-extrabold text-xs flex items-center justify-center gap-1.5 cursor-pointer whitespace-nowrap"
          >
            <BookOpen className="w-4 h-4 text-cyan-400 shrink-0" />
            <span>{lang === 'ar' ? 'دليل الإعداد خطوة بخطوة' : 'First-Time Setup Guide'}</span>
          </button>
        </div>
      </div>
    </div>
  );
};
