import React, { useEffect, useRef, useState } from 'react';
import {
  Check,
  Clock,
  Download,
  Flag,
  Fuel,
  Gauge,
  History,
  RotateCcw,
  Route,
  Trash2,
  X,
  Zap,
} from 'lucide-react';
import { AppLanguage, TripHistoryEntry, TripStats } from '../../types/automotive';
import { Dictionary } from '../../i18n/translations';
import {
  buildCurrentTripCsvRow,
  buildHistoryTripCsvRow,
  formatCsvFilename,
  serializeTripsToCsv,
  triggerCsvDownload,
} from '../../utils/tripCsvExport';

interface TripSummaryModalProps {
  open: boolean;
  autoTriggered: boolean;
  initialTab?: 'current' | 'history';
  lang: AppLanguage;
  stats: TripStats;
  history: TripHistoryEntry[];
  currentRouteName?: string;
  t: Dictionary;
  onResetTrip: () => void;
  onDeleteHistoryItem: (id: string) => void;
  onClearHistory: () => void;
  onCsvDownloaded?: (message: string) => void;
  onClose: () => void;
}

function formatDuration(totalSeconds: number): string {
  const secs = Math.max(0, Math.floor(totalSeconds));
  const hours = Math.floor(secs / 3600);
  const mins = Math.floor((secs % 3600) / 60);
  const remSecs = secs % 60;
  if (hours > 0) {
    return `${hours}:${String(mins).padStart(2, '0')}:${String(remSecs).padStart(2, '0')}`;
  }
  return `${String(mins).padStart(2, '0')}:${String(remSecs).padStart(2, '0')}`;
}

export const TripSummaryModal: React.FC<TripSummaryModalProps> = ({
  open,
  autoTriggered,
  initialTab = 'current',
  lang,
  stats,
  history,
  currentRouteName,
  t,
  onResetTrip,
  onDeleteHistoryItem,
  onClearHistory,
  onCsvDownloaded,
  onClose,
}) => {
  const [tab, setTab] = useState<'current' | 'history'>(initialTab);
  const [downloadedScope, setDownloadedScope] = useState<'current' | 'history' | null>(null);
  const feedbackTimerRef = useRef<number | null>(null);

  useEffect(() => {
    if (open) {
      setTab(initialTab);
      setDownloadedScope(null);
    }
  }, [open, initialTab]);

  useEffect(() => {
    return () => {
      if (feedbackTimerRef.current !== null) {
        window.clearTimeout(feedbackTimerRef.current);
      }
    };
  }, []);

  if (!open) return null;

  const showDownloadedFeedback = (scope: 'current' | 'history') => {
    setDownloadedScope(scope);
    if (feedbackTimerRef.current !== null) {
      window.clearTimeout(feedbackTimerRef.current);
    }
    feedbackTimerRef.current = window.setTimeout(() => {
      setDownloadedScope(null);
      feedbackTimerRef.current = null;
    }, 2200);
    onCsvDownloaded?.(t.tripSummary.csvDownloadedToast);
  };

  const handleDownloadCurrentCsv = () => {
    const fallbackRoute = lang === 'ar' ? 'رحلة بروتون ساجا' : 'Proton Saga Trip';
    const row = buildCurrentTripCsvRow(stats, currentRouteName?.trim() || fallbackRoute);
    const csv = serializeTripsToCsv([row]);
    if (triggerCsvDownload(csv, formatCsvFilename('proton-saga-trip'))) {
      showDownloadedFeedback('current');
    }
  };

  const handleDownloadHistoryCsv = () => {
    if (history.length === 0) return;
    const rows = history.map((item) => buildHistoryTripCsvRow(item, lang));
    const csv = serializeTripsToCsv(rows);
    if (triggerCsvDownload(csv, formatCsvFilename('proton-saga-trip-history'))) {
      showDownloadedFeedback('history');
    }
  };

  const isRedlineReached = stats.maxRpm >= 5500;
  const totalHistoryKm = history.reduce((sum, item) => sum + item.distanceKm, 0);
  const avgHistoryFuel =
    history.length > 0
      ? history.reduce((sum, item) => sum + item.avgConsumptionL100, 0) / history.length
      : 0;

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-labelledby="trip-summary-title"
      className="fixed inset-0 z-50 bg-black/75 backdrop-blur-md flex items-center justify-center p-4"
    >
      <div className="w-full max-w-3xl max-h-[88vh] rounded-[30px] liquid-glass shadow-2xl p-5 flex flex-col gap-4 overflow-hidden">
        {/* Header + Current / History Segmented Control */}
        <div className="flex flex-wrap items-center justify-between gap-3 shrink-0">
          <div className="flex items-center gap-3 text-start">
            <div className="w-11 h-11 rounded-2xl bg-cyan-500/15 text-sky-600 dark:text-cyan-400 flex items-center justify-center shrink-0">
              {tab === 'current' ? <Flag className="w-5 h-5" /> : <History className="w-5 h-5" />}
            </div>
            <div>
              <h2
                id="trip-summary-title"
                className="text-lg font-extrabold text-slate-900 dark:text-white"
              >
                {tab === 'current'
                  ? t.tripSummary.title
                  : lang === 'ar'
                  ? 'سجل الرحلات السابقة'
                  : 'Trip History'}
              </h2>
              <p className="text-xs font-semibold text-slate-500 dark:text-slate-400 mt-0.5">
                {tab === 'current'
                  ? autoTriggered
                    ? t.tripSummary.subtitleAuto
                    : t.tripSummary.subtitleManual
                  : lang === 'ar'
                  ? `${history.length} رحلات مسجلة · إجمالي ${totalHistoryKm.toFixed(1)} كم`
                  : `${history.length} recorded trips · ${totalHistoryKm.toFixed(1)} km total`}
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            <div className="flex items-center gap-1 p-1 rounded-2xl bg-slate-100 dark:bg-[#0D1018]">
              <button
                type="button"
                onClick={() => setTab('current')}
                className={`min-h-[40px] px-4 rounded-xl text-xs font-extrabold cursor-pointer transition-colors ${
                  tab === 'current'
                    ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                    : 'text-slate-600 dark:text-slate-300'
                }`}
              >
                {lang === 'ar' ? 'الرحلة الحالية' : 'Current Trip'}
              </button>
              <button
                type="button"
                onClick={() => setTab('history')}
                className={`min-h-[40px] px-4 rounded-xl text-xs font-extrabold cursor-pointer transition-colors ${
                  tab === 'history'
                    ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                    : 'text-slate-600 dark:text-slate-300'
                }`}
              >
                {lang === 'ar' ? `السجل (${history.length})` : `History (${history.length})`}
              </button>
            </div>

            <button
              type="button"
              onClick={onClose}
              aria-label={t.tripSummary.continueDriving}
              className="w-11 h-11 rounded-full bg-slate-100 dark:bg-white/[0.08] hover:bg-slate-200 dark:hover:bg-white/[0.14] text-slate-700 dark:text-white flex items-center justify-center cursor-pointer"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
        </div>

        {/* Tab 1: Current Session Trip Summary */}
        {tab === 'current' ? (
          <div className="flex flex-col gap-4">
            <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
              {/* Distance Covered */}
              <div className="rounded-2xl bg-slate-50 dark:bg-[#1B202C] p-4 flex flex-col justify-between gap-2 text-start">
                <div className="flex items-center justify-between text-xs font-bold text-slate-500 dark:text-slate-400">
                  <span>{t.tripSummary.distanceLabel}</span>
                  <Route className="w-4 h-4 text-sky-600 dark:text-cyan-400 shrink-0" />
                </div>
                <div className="flex items-baseline gap-1.5">
                  <span className="font-telemetry text-2xl sm:text-3xl font-extrabold text-slate-900 dark:text-white tabular-nums">
                    {stats.distanceKm.toFixed(2)}
                  </span>
                  <span className="text-xs sm:text-sm font-bold text-slate-500 dark:text-slate-400">
                    {t.tripSummary.kmUnit}
                  </span>
                </div>
              </div>

              {/* Fuel Consumption */}
              <div className="rounded-2xl bg-slate-50 dark:bg-[#1B202C] p-4 flex flex-col justify-between gap-2 text-start">
                <div className="flex items-center justify-between text-xs font-bold text-slate-500 dark:text-slate-400">
                  <span>{t.tripSummary.fuelConsumptionLabel}</span>
                  <Fuel className="w-4 h-4 text-emerald-500 shrink-0" />
                </div>
                <div className="flex items-baseline gap-1.5">
                  <span className="font-telemetry text-2xl sm:text-3xl font-extrabold text-slate-900 dark:text-white tabular-nums">
                    {stats.avgConsumptionL100 !== null ? stats.avgConsumptionL100.toFixed(1) : '--'}
                  </span>
                  <span className="text-xs font-bold text-slate-500 dark:text-slate-400">
                    {t.cockpit.fuelUnitL100}
                  </span>
                </div>
              </div>

              {/* Average Speed */}
              <div className="rounded-2xl bg-slate-50 dark:bg-[#1B202C] p-4 flex flex-col justify-between gap-2 text-start">
                <div className="flex items-center justify-between text-xs font-bold text-slate-500 dark:text-slate-400">
                  <span>{t.tripSummary.avgSpeedLabel}</span>
                  <Gauge className="w-4 h-4 text-sky-500 dark:text-cyan-400 shrink-0" />
                </div>
                <div className="flex items-baseline gap-1.5">
                  <span className="font-telemetry text-2xl sm:text-3xl font-extrabold text-slate-900 dark:text-white tabular-nums">
                    {Math.round(stats.averageSpeedKmh)}
                  </span>
                  <span className="text-xs sm:text-sm font-bold text-slate-500 dark:text-slate-400">
                    {t.cockpit.kmh}
                  </span>
                </div>
              </div>

              {/* Max RPM */}
              <div className="rounded-2xl bg-slate-50 dark:bg-[#1B202C] p-4 flex flex-col justify-between gap-2 text-start">
                <div className="flex items-center justify-between text-xs font-bold text-slate-500 dark:text-slate-400">
                  <span>{t.tripSummary.maxRpmLabel}</span>
                  <Zap
                    className={`w-4 h-4 shrink-0 ${
                      isRedlineReached ? 'text-red-500' : 'text-amber-500'
                    }`}
                  />
                </div>
                <div className="flex items-baseline gap-1.5">
                  <span
                    className={`font-telemetry text-2xl sm:text-3xl font-extrabold tabular-nums ${
                      isRedlineReached
                        ? 'text-red-500'
                        : 'text-slate-900 dark:text-white'
                    }`}
                  >
                    {stats.maxRpm.toLocaleString('en-US')}
                  </span>
                  <span className="text-xs font-bold text-slate-500 dark:text-slate-400">
                    {t.cockpit.rpm}
                  </span>
                </div>
              </div>
            </div>

            {/* Clean Metadata Line */}
            <div className="flex flex-wrap items-center justify-start gap-x-4 gap-y-1 px-1 text-xs font-bold text-slate-500 dark:text-slate-400">
              <span className="inline-flex items-center gap-1.5">
                <Clock className="w-3.5 h-3.5 text-sky-600 dark:text-cyan-400" />
                <span>{t.tripSummary.drivingTime}:</span>
                <span className="font-telemetry text-slate-800 dark:text-slate-200 tabular-nums">
                  {formatDuration(stats.movingSeconds)}
                </span>
              </span>
              <span aria-hidden="true">·</span>
              <span>
                {t.tripSummary.topSpeed}:{' '}
                <span className="font-telemetry text-slate-800 dark:text-slate-200 tabular-nums">
                  {stats.maxSpeedKmh} {t.cockpit.kmh}
                </span>
              </span>
            </div>

            {/* Actions */}
            <div className="flex flex-col sm:flex-row items-stretch sm:items-center gap-2.5 pt-1">
              <button
                type="button"
                onClick={onClose}
                className="flex-1 min-h-[52px] px-5 rounded-2xl bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018] font-extrabold text-base flex items-center justify-center gap-2 cursor-pointer active:scale-[0.98]"
              >
                <span>{t.tripSummary.continueDriving}</span>
              </button>

              <button
                type="button"
                onClick={handleDownloadCurrentCsv}
                className={`min-h-[52px] px-4 rounded-2xl font-extrabold text-sm flex items-center justify-center gap-2 cursor-pointer active:scale-[0.98] transition-colors ${
                  downloadedScope === 'current'
                    ? 'bg-emerald-600 text-white'
                    : 'bg-emerald-500/15 hover:bg-emerald-500/25 text-emerald-700 dark:text-emerald-300 border border-emerald-500/30'
                }`}
              >
                {downloadedScope === 'current' ? (
                  <Check className="w-4 h-4 shrink-0" />
                ) : (
                  <Download className="w-4 h-4 shrink-0" />
                )}
                <span>
                  {downloadedScope === 'current'
                    ? t.tripSummary.csvDownloaded
                    : t.tripSummary.downloadCsv}
                </span>
              </button>

              <button
                type="button"
                onClick={onResetTrip}
                className="min-h-[52px] px-4 rounded-2xl bg-slate-200 dark:bg-[#1E2534] hover:bg-slate-300 dark:hover:bg-[#273044] text-slate-900 dark:text-white font-extrabold text-sm flex items-center justify-center gap-2 cursor-pointer active:scale-[0.98]"
              >
                <RotateCcw className="w-4 h-4 shrink-0" />
                <span>{lang === 'ar' ? 'حفظ وبدء رحلة جديدة' : 'Save & Start New Trip'}</span>
              </button>
            </div>
          </div>
        ) : (
          /* Tab 2: Trip History Log */
          <div className="flex-1 min-h-0 flex flex-col gap-3 overflow-hidden">
            {/* Totals Bar */}
            {history.length > 0 && (
              <div className="flex flex-wrap items-center justify-between gap-3 px-3 py-2 rounded-2xl bg-slate-50 dark:bg-[#1B202C] text-xs font-bold text-slate-600 dark:text-slate-300 shrink-0">
                <div className="flex flex-wrap items-center gap-4">
                  <span>
                    {lang === 'ar' ? 'إجمالي المسافة:' : 'Total Distance:'}{' '}
                    <strong className="font-telemetry text-slate-900 dark:text-white">
                      {totalHistoryKm.toFixed(1)} {t.tripSummary.kmUnit}
                    </strong>
                  </span>
                  <span>
                    {lang === 'ar' ? 'متوسط الاستهلاك:' : 'Avg Fuel:'}{' '}
                    <strong className="font-telemetry text-emerald-600 dark:text-emerald-400">
                      {avgHistoryFuel.toFixed(1)} {t.cockpit.fuelUnitL100}
                    </strong>
                  </span>
                </div>
                <div className="flex items-center gap-3">
                  <button
                    type="button"
                    onClick={handleDownloadHistoryCsv}
                    className={`min-h-[34px] px-3 rounded-xl font-extrabold text-xs inline-flex items-center gap-1.5 cursor-pointer transition-colors ${
                      downloadedScope === 'history'
                        ? 'bg-emerald-600 text-white'
                        : 'bg-emerald-500/15 hover:bg-emerald-500/25 text-emerald-700 dark:text-emerald-300 border border-emerald-500/30'
                    }`}
                  >
                    {downloadedScope === 'history' ? (
                      <Check className="w-3.5 h-3.5 shrink-0" />
                    ) : (
                      <Download className="w-3.5 h-3.5 shrink-0" />
                    )}
                    <span>
                      {downloadedScope === 'history'
                        ? t.tripSummary.csvDownloaded
                        : t.tripSummary.downloadCsv}
                    </span>
                  </button>
                  <button
                    type="button"
                    onClick={onClearHistory}
                    className="text-red-500 hover:underline font-extrabold cursor-pointer"
                  >
                    {lang === 'ar' ? 'مسح السجل' : 'Clear All'}
                  </button>
                </div>
              </div>
            )}

            {/* Scrollable Past Trips */}
            <div className="flex-1 min-h-0 overflow-y-auto auto-scroll flex flex-col gap-2 pe-1">
              {history.length === 0 ? (
                <div className="py-10 text-center text-sm font-bold text-slate-500 dark:text-slate-400">
                  {lang === 'ar'
                    ? 'لا توجد رحلات محفوظة بعد. اضغط «حفظ وبدء رحلة جديدة» لتسجيل رحلتك الحالية.'
                    : 'No saved trips yet. Tap "Save & Start New Trip" to record your current session.'}
                </div>
              ) : (
                history.map((item) => {
                  const dateText = new Date(item.endedAt).toLocaleString(
                    lang === 'ar' ? 'ar-EG' : 'en-US',
                    {
                      month: 'short',
                      day: 'numeric',
                      hour: 'numeric',
                      minute: '2-digit',
                    }
                  );
                  return (
                    <div
                      key={item.id}
                      className="rounded-2xl bg-slate-50 dark:bg-[#1B202C] px-4 py-3 flex items-center justify-between gap-3"
                    >
                      <div className="min-w-0 text-start">
                        <div className="text-sm font-extrabold text-slate-900 dark:text-white truncate">
                          {lang === 'ar' ? item.routeNameAr : item.routeNameEn}
                        </div>
                        <div className="text-[11px] font-semibold text-slate-500 dark:text-slate-400 mt-0.5 flex flex-wrap items-center gap-2">
                          <span>{dateText}</span>
                          <span aria-hidden="true">·</span>
                          <span className="font-telemetry">{formatDuration(item.movingSeconds)}</span>
                          <span aria-hidden="true">·</span>
                          <span className="inline-flex items-center gap-1 font-telemetry text-emerald-600 dark:text-emerald-400">
                            <Fuel className="w-3 h-3" />
                            {item.avgConsumptionL100.toFixed(1)} {t.cockpit.fuelUnitL100}
                          </span>
                        </div>
                      </div>

                      <div className="flex items-center gap-4 shrink-0">
                        <div className="text-end font-telemetry">
                          <div className="text-sm font-extrabold text-slate-900 dark:text-white tabular-nums">
                            {item.distanceKm.toFixed(1)} {t.tripSummary.kmUnit}
                          </div>
                          <div className="text-[11px] font-bold text-slate-500 dark:text-slate-400 tabular-nums">
                            {Math.round(item.averageSpeedKmh)} {t.cockpit.kmh} · {item.maxRpm} RPM
                          </div>
                        </div>

                        <button
                          type="button"
                          onClick={() => onDeleteHistoryItem(item.id)}
                          aria-label="Delete trip"
                          className="w-9 h-9 rounded-xl bg-slate-200/70 dark:bg-white/[0.06] hover:bg-red-500/20 text-slate-500 hover:text-red-500 flex items-center justify-center cursor-pointer"
                        >
                          <Trash2 className="w-4 h-4" />
                        </button>
                      </div>
                    </div>
                  );
                })
              )}
            </div>
          </div>
        )}
      </div>
    </div>
  );
};
