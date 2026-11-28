import React, { useState } from 'react';
import {
  Bluetooth,
  Cable,
  Car,
  FileText,
  Gauge,
  Languages,
  RefreshCw,
  Server,
  Smartphone,
  Wrench,
} from 'lucide-react';
import { AppLanguage, ObdConnectionState } from '../types/automotive';

export interface NativeLinkStatus {
  serverRunning: boolean;
  cableConnected: boolean;
  carConnected: boolean;
  accessoryManufacturer: string;
  accessoryModel: string;
  accessoryDescription: string;
  bluetoothEnabled: boolean;
  gpsEnabled: boolean;
  notificationAccessGranted: boolean;
  isPhoneFormFactor: boolean;
}

interface PhoneCompanionViewProps {
  lang: AppLanguage;
  linkStatus: NativeLinkStatus;
  obdState: ObdConnectionState;
  gpsLocked: boolean;
  onToggleLang: () => void;
  onOpenCarCockpit: () => void;
  onLaunchCarbitLink: () => void;
  onLaunchAndroidAuto: () => void;
  onDisconnect: () => void;
  onRefreshStatus: () => void;
  onSendLogs: () => void;
  onOpenTutorial: () => void;
  onOpenDiagnostics: () => void;
}

export const PhoneCompanionView: React.FC<PhoneCompanionViewProps> = ({
  lang,
  linkStatus,
  obdState,
  gpsLocked,
  onToggleLang,
  onOpenCarCockpit,
  onLaunchCarbitLink,
  onLaunchAndroidAuto,
  onDisconnect,
  onRefreshStatus,
  onSendLogs,
  onOpenTutorial,
  onOpenDiagnostics,
}) => {
  const [refreshing, setRefreshing] = useState(false);

  const isConnected = linkStatus.carConnected || linkStatus.cableConnected;
  const serverActive = linkStatus.serverRunning;
  const cableActive = linkStatus.cableConnected;
  const carActive = linkStatus.carConnected;

  const handleRefresh = () => {
    setRefreshing(true);
    onRefreshStatus();
    window.setTimeout(() => setRefreshing(false), 650);
  };

  const primaryStatusLabel = carActive
    ? lang === 'ar'
      ? 'متصل بالسيارة'
      : 'Connected'
    : cableActive
    ? lang === 'ar'
      ? 'تم توصيل كابل USB'
      : 'USB Cable Detected'
    : lang === 'ar'
    ? 'في انتظار توصيل السيارة'
    : 'Ready to Connect';

  const statusSubtitle = carActive
    ? lang === 'ar'
      ? 'لوحة القيادة جاهزة على شاشة Proton Saga 2025'
      : 'Car display link is active on your Proton Saga screen.'
    : cableActive && !serverActive
    ? lang === 'ar'
      ? 'الكابل متصل — افتح خادم Android Auto (5277) أو CarbitLink لعرض الداشبورد على الشاشة'
      : 'USB cable attached — start Android Auto Head Unit Server or CarbitLink to project.'
    : lang === 'ar'
    ? 'وصّل الهاتف بمنفذ USB بالسيارة أو افتح CarbitLink لعرض لوحة القيادة على شاشة السيارة'
    : 'Plug into the Proton Saga USB port or launch CarbitLink to display the cockpit on your car screen.';

  return (
    <div className="h-screen w-screen overflow-y-auto bg-[#060E0D] text-slate-100 flex flex-col justify-between px-6 py-7 select-none">
      {/* Top Brand Header */}
      <header className="w-full max-w-md mx-auto flex items-start justify-between gap-4">
        <div className="flex items-start gap-3.5 text-start">
          <div className="w-11 h-11 rounded-full bg-gradient-to-b from-slate-200 to-slate-500 p-[2px] shadow-lg shrink-0 mt-0.5">
            <div className="w-full h-full rounded-full bg-[#091514] flex items-center justify-center">
              <Car className="w-5 h-5 text-teal-300" />
            </div>
          </div>
          <div className="min-w-0">
            <h1 className="text-lg font-extrabold tracking-wide text-teal-300">
              SAGA DRIVE LINK
            </h1>
            <p className="text-xs font-semibold text-slate-400 mt-0.5">
              Proton Saga 2025 · Phone Companion
            </p>
            <div className="text-[11px] font-telemetry text-slate-500 mt-1 flex items-center gap-2">
              <span>{gpsLocked ? (lang === 'ar' ? 'GPS متصل' : 'GPS Lock') : (lang === 'ar' ? 'GPS بانتظار الإشارة' : 'GPS Waiting')}</span>
              <span aria-hidden="true">·</span>
              <span>
                {obdState === 'connected'
                  ? 'OBD2 Live'
                  : lang === 'ar'
                  ? 'OBD2 غير متصل'
                  : 'OBD2 Offline'}
              </span>
            </div>
          </div>
        </div>

        <button
          type="button"
          onClick={onToggleLang}
          aria-label="Toggle language"
          className="min-h-[44px] min-w-[44px] rounded-xl bg-white/[0.05] hover:bg-white/[0.1] border border-white/[0.08] text-slate-300 flex items-center justify-center cursor-pointer shrink-0"
        >
          <Languages className="w-4 h-4" />
        </button>
      </header>

      {/* Center Focal Ring Anchor */}
      <main className="w-full max-w-md mx-auto flex-1 flex flex-col items-center justify-center py-6 gap-6">
        <button
          type="button"
          onClick={handleRefresh}
          aria-label={lang === 'ar' ? 'تحديث حالة الاتصال' : 'Refresh connection status'}
          className="relative w-56 h-56 flex items-center justify-center cursor-pointer active:scale-[0.98] transition-transform"
        >
          {/* Outer Ambient Halo */}
          <div
            className={`absolute inset-0 rounded-full transition-opacity duration-500 ${
              isConnected
                ? 'bg-teal-400/18 blur-2xl opacity-100'
                : 'bg-teal-500/8 blur-2xl opacity-60'
            }`}
          />

          {/* Outer Ring */}
          <div
            className={`relative w-48 h-48 rounded-full p-[10px] transition-colors duration-300 ${
              isConnected
                ? 'bg-gradient-to-b from-teal-300 via-emerald-400/80 to-teal-900/70 shadow-[0_0_45px_rgba(45,212,191,0.35)]'
                : 'bg-gradient-to-b from-slate-600/70 via-slate-700/40 to-slate-900/80'
            }`}
          >
            {/* Middle Ring */}
            <div className="w-full h-full rounded-full bg-[#091514] p-2.5 flex items-center justify-center">
              <div
                className={`w-full h-full rounded-full border flex flex-col items-center justify-center gap-2.5 transition-colors ${
                  isConnected
                    ? 'border-teal-400/45 bg-[#0D1E1C]'
                    : 'border-white/[0.08] bg-[#0B1413]'
                }`}
              >
                <Car
                  className={`w-11 h-11 transition-colors ${
                    isConnected ? 'text-white' : 'text-slate-400'
                  }`}
                />
                <span
                  className={`text-xs font-extrabold tracking-[0.14em] ${
                    isConnected ? 'text-teal-300' : 'text-slate-400'
                  }`}
                >
                  {carActive
                    ? 'CONNECTED'
                    : cableActive
                    ? 'USB LINKED'
                    : 'STANDBY'}
                </span>
              </div>
            </div>
          </div>
        </button>

        {/* Primary Status Headline & Honest Guidance */}
        <div className="text-center max-w-xs space-y-2">
          <h2 className="text-3xl font-extrabold tracking-tight text-white">
            {primaryStatusLabel}
          </h2>
          <p className="text-sm font-medium text-slate-400 leading-relaxed">
            {statusSubtitle}
          </p>
          {linkStatus.accessoryManufacturer && (
            <p className="text-xs font-telemetry text-teal-300/90 pt-1" dir="ltr">
              USB: {linkStatus.accessoryManufacturer} {linkStatus.accessoryModel}
            </p>
          )}
        </div>

        {/* 3 Real Hardware Status Nodes: SERVER · CABLE · CAR */}
        <div className="w-full max-w-xs grid grid-cols-3 gap-4 pt-2">
          <button
            type="button"
            onClick={onLaunchAndroidAuto}
            className="flex flex-col items-center gap-2.5 cursor-pointer group"
          >
            <div
              className={`w-14 h-14 rounded-full flex items-center justify-center transition-all border ${
                serverActive
                  ? 'bg-teal-400/15 border-teal-400/50 text-teal-300 shadow-[0_0_24px_rgba(45,212,191,0.3)]'
                  : 'bg-white/[0.04] border-white/[0.1] text-slate-500 group-hover:text-slate-300'
              }`}
            >
              <Server className="w-6 h-6" />
            </div>
            <span className="text-[11px] font-bold tracking-[0.12em] text-slate-400">
              SERVER
            </span>
          </button>

          <button
            type="button"
            onClick={handleRefresh}
            className="flex flex-col items-center gap-2.5 cursor-pointer group"
          >
            <div
              className={`w-14 h-14 rounded-full flex items-center justify-center transition-all border ${
                cableActive
                  ? 'bg-teal-400/15 border-teal-400/50 text-teal-300 shadow-[0_0_24px_rgba(45,212,191,0.3)]'
                  : 'bg-white/[0.04] border-white/[0.1] text-slate-500 group-hover:text-slate-300'
              }`}
            >
              <Cable className="w-6 h-6" />
            </div>
            <span className="text-[11px] font-bold tracking-[0.12em] text-slate-400">
              CABLE
            </span>
          </button>

          <button
            type="button"
            onClick={onLaunchCarbitLink}
            className="flex flex-col items-center gap-2.5 cursor-pointer group"
          >
            <div
              className={`w-14 h-14 rounded-full flex items-center justify-center transition-all border ${
                carActive
                  ? 'bg-teal-400/15 border-teal-400/50 text-teal-300 shadow-[0_0_24px_rgba(45,212,191,0.3)]'
                  : 'bg-white/[0.04] border-white/[0.1] text-slate-500 group-hover:text-slate-300'
              }`}
            >
              <Car className="w-6 h-6" />
            </div>
            <span className="text-[11px] font-bold tracking-[0.12em] text-slate-400">
              CAR
            </span>
          </button>
        </div>
      </main>

      {/* Bottom Thumb-Zone Controls */}
      <footer className="w-full max-w-md mx-auto flex flex-col items-center gap-3 pb-2">
        {/* Primary CTA: Open Landscape Car Dashboard (for CarbitLink mirroring or car display) */}
        <button
          type="button"
          onClick={onOpenCarCockpit}
          className="w-full min-h-[52px] px-5 rounded-2xl bg-teal-400 hover:bg-teal-300 text-[#051412] font-extrabold text-sm flex items-center justify-center gap-2.5 shadow-lg shadow-teal-500/15 active:scale-[0.98] transition-all cursor-pointer"
        >
          <Gauge className="w-5 h-5 shrink-0" />
          <span>
            {lang === 'ar'
              ? 'فتح شاشة الداشبورد (للشاشة الأفقية / CarbitLink)'
              : 'Open Car Cockpit Dashboard'}
          </span>
        </button>

        {/* Secondary Quick Row: CarbitLink Mirroring + Diagnostics + Setup Guide */}
        <div className="w-full grid grid-cols-3 gap-2">
          <button
            type="button"
            onClick={onLaunchCarbitLink}
            className="min-h-[44px] px-2.5 rounded-xl bg-white/[0.05] hover:bg-white/[0.09] border border-white/[0.08] text-slate-200 text-xs font-bold flex items-center justify-center gap-1.5 cursor-pointer"
          >
            <Smartphone className="w-3.5 h-3.5 text-teal-300 shrink-0" />
            <span className="truncate">CarbitLink</span>
          </button>

          <button
            type="button"
            onClick={onOpenDiagnostics}
            className="min-h-[44px] px-2.5 rounded-xl bg-white/[0.05] hover:bg-white/[0.09] border border-white/[0.08] text-slate-200 text-xs font-bold flex items-center justify-center gap-1.5 cursor-pointer"
          >
            <Wrench className="w-3.5 h-3.5 text-amber-400 shrink-0" />
            <span className="truncate">{lang === 'ar' ? 'فحص' : 'Check'}</span>
          </button>

          <button
            type="button"
            onClick={onOpenTutorial}
            className="min-h-[44px] px-2.5 rounded-xl bg-white/[0.05] hover:bg-white/[0.09] border border-white/[0.08] text-slate-200 text-xs font-bold flex items-center justify-center gap-1.5 cursor-pointer"
          >
            <Bluetooth className="w-3.5 h-3.5 text-sky-400 shrink-0" />
            <span className="truncate">{lang === 'ar' ? 'دليل الربط' : 'Setup'}</span>
          </button>
        </div>

        {/* Clean Action Links matching Saga Link bottom stack */}
        <div className="w-full flex flex-col items-center gap-1 pt-2">
          <button
            type="button"
            onClick={isConnected ? onDisconnect : handleRefresh}
            className="min-h-[44px] px-6 text-base font-bold text-teal-300 hover:text-teal-200 flex items-center gap-2 cursor-pointer"
          >
            {refreshing && <RefreshCw className="w-4 h-4 animate-spin" />}
            <span>
              {isConnected
                ? lang === 'ar'
                  ? 'قطع الاتصال'
                  : 'Disconnect'
                : lang === 'ar'
                ? 'فحص الاتصال الآن'
                : 'Scan Connection'}
            </span>
          </button>

          <button
            type="button"
            onClick={onSendLogs}
            className="min-h-[44px] px-6 text-sm font-semibold text-teal-400/85 hover:text-teal-300 flex items-center gap-1.5 cursor-pointer"
          >
            <FileText className="w-4 h-4" />
            <span>{lang === 'ar' ? 'إرسال سجلات الاتصال (Send logs)' : 'Send logs'}</span>
          </button>
        </div>
      </footer>
    </div>
  );
};
