import React from 'react';
import {
  Bell,
  Bluetooth,
  BluetoothConnected,
  BookOpen,
  CheckCircle2,
  Code2,
  Flag,
  Gauge,
  Languages,
  Moon,
  PhoneIncoming,
  Radar,
  ShieldCheck,
  Sliders,
  Smartphone,
  Sun,
  Volume2,
  Wrench,
} from 'lucide-react';
import {
  AppLanguage,
  CallRoutingMode,
  DrivingScenario,
  Obd2Telemetry,
  ObdConnectionState,
  ObdDevice,
  PermissionItem,
  ThemeMode,
  UiScale,
} from '../../types/automotive';
import { Dictionary } from '../../i18n/translations';

interface SettingsScreenProps {
  lang: AppLanguage;
  t: Dictionary;
  theme: ThemeMode;
  uiScale: UiScale;
  demoMode: boolean;
  scenario: DrivingScenario;
  manualSpeedKmh: number;
  manualLimitKmh: number;
  overspeedBeep: boolean;
  radarAlertsEnabled: boolean;
  obdState: ObdConnectionState;
  selectedObdDeviceId: string | null;
  pairedObdDevices: ObdDevice[];
  autoReconnect: boolean;
  telemetry: Obd2Telemetry;
  permissions: PermissionItem[];
  callRoute: CallRoutingMode;
  onSetLang: (lang: AppLanguage) => void;
  onSetTheme: (theme: ThemeMode) => void;
  onSetUiScale: (scale: UiScale) => void;
  onToggleDemoMode: (enabled: boolean) => void;
  onSetScenario: (scenario: DrivingScenario) => void;
  onSetManualSpeed: (speed: number) => void;
  onSetManualLimit: (limit: number) => void;
  onToggleOverspeedBeep: () => void;
  onToggleRadarAlerts: () => void;
  onConnectObdDevice: (device: ObdDevice) => void;
  onDisconnectObd: () => void;
  onRefreshObdDevices: () => void;
  onToggleAutoReconnect: () => void;
  onRequestPermission: (id: string) => void;
  onSetCallRoute: (route: CallRoutingMode) => void;
  onSimulateIncomingCall: () => void;
  onSimulateNotification: () => void;
  onOpenTutorial: () => void;
  onOpenDiagnostics: () => void;
  connectionIssueCount: number;
  onPreviewTripSummary: () => void;
  onOpenKotlinModal: () => void;
}

export const SettingsScreen: React.FC<SettingsScreenProps> = ({
  lang,
  t,
  theme,
  uiScale,
  demoMode,
  scenario,
  manualSpeedKmh,
  manualLimitKmh,
  overspeedBeep,
  radarAlertsEnabled,
  obdState,
  selectedObdDeviceId,
  pairedObdDevices,
  autoReconnect,
  telemetry,
  permissions,
  callRoute,
  onSetLang,
  onSetTheme,
  onSetUiScale,
  onToggleDemoMode,
  onSetScenario,
  onSetManualSpeed,
  onSetManualLimit,
  onToggleOverspeedBeep,
  onToggleRadarAlerts,
  onConnectObdDevice,
  onDisconnectObd,
  onRefreshObdDevices,
  onToggleAutoReconnect,
  onRequestPermission,
  onSetCallRoute,
  onSimulateIncomingCall,
  onSimulateNotification,
  onOpenTutorial,
  onOpenDiagnostics,
  connectionIssueCount,
  onPreviewTripSummary,
  onOpenKotlinModal,
}) => {
  const scenarios: DrivingScenario[] = [
    'auto_cycle',
    'city_cruise',
    'highway_overspeed',
    'overheat_test',
    'low_battery_test',
    'manual',
  ];

  return (
    <div className="h-full w-full overflow-y-auto auto-scroll pe-1">
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-3 pb-2">
        {/* Card 1: Demo / Simulation Mode (OBD2 Mock Service) */}
        <section className="rounded-2xl bg-white dark:bg-[#151B26] border border-slate-300 dark:border-[#243045] p-4 flex flex-col gap-3">
          <div className="flex items-start justify-between gap-3">
            <div className="text-start">
              <div className="flex items-center gap-2 text-base font-extrabold text-slate-900 dark:text-white">
                <Sliders className="w-5 h-5 text-sky-600 dark:text-cyan-400 shrink-0" />
                <span>{t.settings.demoSection}</span>
              </div>
              <p className="text-xs font-semibold text-slate-500 dark:text-slate-400 mt-1 leading-relaxed">
                {t.settings.demoDesc}
              </p>
            </div>

            <button
              type="button"
              role="switch"
              aria-checked={demoMode}
              onClick={() => onToggleDemoMode(!demoMode)}
              className={`min-h-[44px] min-w-[74px] px-3 rounded-xl font-extrabold text-sm transition-colors cursor-pointer shrink-0 ${
                demoMode
                  ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                  : 'bg-slate-200 dark:bg-[#232E42] text-slate-600 dark:text-slate-300'
              }`}
            >
              {demoMode ? 'ON' : 'OFF'}
            </button>
          </div>

          {/* Driving Scenario Selector */}
          {demoMode && (
            <div className="flex flex-col gap-2 pt-2 border-t border-slate-200 dark:border-[#232F44]">
              <div className="text-xs font-bold text-slate-500 dark:text-slate-400">
                {t.settings.scenarioLabel}
              </div>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                {scenarios.map((sc) => {
                  const active = scenario === sc;
                  return (
                    <button
                      key={sc}
                      type="button"
                      onClick={() => onSetScenario(sc)}
                      className={`min-h-[44px] px-3 rounded-xl text-xs font-extrabold text-start transition-colors cursor-pointer border ${
                        active
                          ? 'bg-cyan-50 dark:bg-cyan-500/15 border-cyan-500 text-cyan-800 dark:text-cyan-300'
                          : 'bg-slate-50 dark:bg-[#101621] border-slate-200 dark:border-[#243045] text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-[#1B2435]'
                      }`}
                    >
                      {t.settings.scenarios[sc]}
                    </button>
                  );
                })}
              </div>

              {scenario === 'manual' && (
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 pt-2">
                  <label className="flex flex-col gap-1.5 text-xs font-bold text-slate-700 dark:text-slate-200">
                    <div className="flex justify-between">
                      <span>{t.settings.manualSpeed}</span>
                      <span className="font-telemetry text-cyan-500">{manualSpeedKmh} km/h</span>
                    </div>
                    <input
                      type="range"
                      min={0}
                      max={150}
                      value={manualSpeedKmh}
                      onChange={(e) => onSetManualSpeed(Number(e.target.value))}
                      className="accent-cyan-500 h-2 cursor-pointer"
                    />
                  </label>
                  <label className="flex flex-col gap-1.5 text-xs font-bold text-slate-700 dark:text-slate-200">
                    <div className="flex justify-between">
                      <span>{t.settings.manualLimit}</span>
                      <span className="font-telemetry text-red-500">{manualLimitKmh} km/h</span>
                    </div>
                    <input
                      type="range"
                      min={40}
                      max={120}
                      step={10}
                      value={manualLimitKmh}
                      onChange={(e) => onSetManualLimit(Number(e.target.value))}
                      className="accent-red-500 h-2 cursor-pointer"
                    />
                  </label>
                </div>
              )}
            </div>
          )}
        </section>

        {/* Card 2: Language, Theme, UI Scale & Audio Alert */}
        <section className="rounded-2xl bg-white dark:bg-[#151B26] border border-slate-300 dark:border-[#243045] p-4 flex flex-col gap-3">
          <div className="flex items-center gap-2 text-base font-extrabold text-slate-900 dark:text-white">
            <Languages className="w-5 h-5 text-sky-600 dark:text-cyan-400 shrink-0" />
            <span>{t.settings.displaySection}</span>
          </div>

          {/* Arabic RTL / English LTR Instant Toggle */}
          <div className="flex items-center justify-between gap-3">
            <span className="text-sm font-bold text-slate-700 dark:text-slate-200">
              {t.settings.languageLabel}
            </span>
            <div className="flex items-center gap-1 p-1 rounded-xl bg-slate-100 dark:bg-[#0E141F] border border-slate-200 dark:border-[#243045]">
              <button
                type="button"
                onClick={() => onSetLang('ar')}
                className={`min-h-[42px] px-4 rounded-lg text-sm font-extrabold cursor-pointer transition-colors ${
                  lang === 'ar'
                    ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                    : 'text-slate-600 dark:text-slate-300'
                }`}
              >
                العربية (RTL)
              </button>
              <button
                type="button"
                onClick={() => onSetLang('en')}
                className={`min-h-[42px] px-4 rounded-lg text-sm font-extrabold cursor-pointer transition-colors ${
                  lang === 'en'
                    ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                    : 'text-slate-600 dark:text-slate-300'
                }`}
              >
                English (LTR)
              </button>
            </div>
          </div>

          {/* Night OLED / Day Theme */}
          <div className="flex items-center justify-between gap-3">
            <span className="text-sm font-bold text-slate-700 dark:text-slate-200">
              {t.settings.themeLabel}
            </span>
            <div className="flex items-center gap-1 p-1 rounded-xl bg-slate-100 dark:bg-[#0E141F] border border-slate-200 dark:border-[#243045]">
              <button
                type="button"
                onClick={() => onSetTheme('dark')}
                className={`min-h-[42px] px-4 rounded-lg text-sm font-extrabold flex items-center gap-1.5 cursor-pointer ${
                  theme === 'dark'
                    ? 'bg-cyan-500 text-[#041018]'
                    : 'text-slate-600 dark:text-slate-300'
                }`}
              >
                <Moon className="w-4 h-4" />
                <span>{t.status.nightMode}</span>
              </button>
              <button
                type="button"
                onClick={() => onSetTheme('light')}
                className={`min-h-[42px] px-4 rounded-lg text-sm font-extrabold flex items-center gap-1.5 cursor-pointer ${
                  theme === 'light'
                    ? 'bg-sky-600 text-white'
                    : 'text-slate-600 dark:text-slate-300'
                }`}
              >
                <Sun className="w-4 h-4" />
                <span>{t.status.dayMode}</span>
              </button>
            </div>
          </div>

          {/* 7-Inch UI Scale */}
          <div className="flex items-center justify-between gap-3">
            <span className="text-sm font-bold text-slate-700 dark:text-slate-200">
              {t.settings.uiScaleLabel}
            </span>
            <div className="flex items-center gap-1 p-1 rounded-xl bg-slate-100 dark:bg-[#0E141F] border border-slate-200 dark:border-[#243045]">
              {([0.9, 1, 1.1] as UiScale[]).map((sc) => (
                <button
                  key={sc}
                  type="button"
                  onClick={() => onSetUiScale(sc)}
                  className={`min-h-[40px] px-3.5 rounded-lg font-telemetry text-xs font-extrabold cursor-pointer ${
                    uiScale === sc
                      ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                      : 'text-slate-600 dark:text-slate-300'
                  }`}
                >
                  {Math.round(sc * 100)}%
                </button>
              ))}
            </div>
          </div>

          {/* Over-Speed Sound Alert */}
          <div className="flex items-center justify-between gap-3 pt-2 border-t border-slate-200 dark:border-[#232F44]">
            <div className="flex items-center gap-2 min-w-0">
              <Volume2 className="w-4 h-4 text-sky-600 dark:text-cyan-400 shrink-0" />
              <div className="min-w-0 text-start">
                <div className="text-sm font-bold text-slate-900 dark:text-white truncate">
                  {t.settings.overspeedBeepLabel}
                </div>
                <div className="text-[11px] font-semibold text-slate-500 dark:text-slate-400 truncate">
                  {t.settings.overspeedBeepDesc}
                </div>
              </div>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={overspeedBeep}
              onClick={onToggleOverspeedBeep}
              className={`min-h-[42px] min-w-[66px] px-3 rounded-xl font-extrabold text-xs cursor-pointer shrink-0 ${
                overspeedBeep
                  ? 'bg-emerald-500 text-slate-950'
                  : 'bg-slate-200 dark:bg-[#232E42] text-slate-600 dark:text-slate-300'
              }`}
            >
              {overspeedBeep ? 'ON' : 'OFF'}
            </button>
          </div>

          {/* Radarbot Speed Camera Alerts Toggle */}
          <div className="flex items-center justify-between gap-3 pt-2 border-t border-slate-200 dark:border-[#232F44]">
            <div className="flex items-center gap-2 min-w-0">
              <Radar className="w-4 h-4 text-amber-500 shrink-0" />
              <div className="min-w-0 text-start">
                <div className="text-sm font-bold text-slate-900 dark:text-white truncate">
                  {lang === 'ar' ? 'تنبيهات الرادار والكاميرات (Radarbot)' : 'Speed Camera Radar Alerts (Radarbot)'}
                </div>
                <div className="text-[11px] font-semibold text-slate-500 dark:text-slate-400 truncate">
                  {lang === 'ar'
                    ? 'تنبيه صوتي ومرئي عند الاقتراب من الرادارات الثابتة والمتحركة (800م)'
                    : 'Visual + chime countdown alerts within 800m of known & OSM speed cameras'}
                </div>
              </div>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={radarAlertsEnabled}
              onClick={onToggleRadarAlerts}
              className={`min-h-[42px] min-w-[66px] px-3 rounded-xl font-extrabold text-xs cursor-pointer shrink-0 ${
                radarAlertsEnabled
                  ? 'bg-amber-500 text-slate-950'
                  : 'bg-slate-200 dark:bg-[#232E42] text-slate-600 dark:text-slate-300'
              }`}
            >
              {radarAlertsEnabled ? 'ON' : 'OFF'}
            </button>
          </div>
        </section>

        {/* Card 3: Bluetooth OBD2 (ELM327 SPP) */}
        <section className="rounded-2xl bg-white dark:bg-[#151B26] border border-slate-300 dark:border-[#243045] p-4 flex flex-col gap-3">
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-2 text-base font-extrabold text-slate-900 dark:text-white">
              <Bluetooth className="w-5 h-5 text-sky-600 dark:text-cyan-400 shrink-0" />
              <span>{t.settings.obdSection}</span>
            </div>
            {obdState === 'connected' && (
              <button
                type="button"
                onClick={onDisconnectObd}
                className="min-h-[38px] px-3 rounded-xl bg-red-500/15 text-red-600 dark:text-red-400 border border-red-500/30 text-xs font-extrabold cursor-pointer"
              >
                {t.settings.obdDisconnect}
              </button>
            )}
          </div>

          <div className="flex items-center justify-between gap-2">
            <div className="text-xs font-bold text-slate-500 dark:text-slate-400">
              {t.settings.obdPairedDevices}
            </div>
            <button
              type="button"
              onClick={onRefreshObdDevices}
              className="text-xs font-extrabold text-sky-600 dark:text-cyan-400 hover:underline cursor-pointer"
            >
              {lang === 'ar' ? 'تحديث القائمة' : 'Refresh'}
            </button>
          </div>

          <div className="flex flex-col gap-2">
            {pairedObdDevices.length === 0 ? (
              <div className="p-3 rounded-xl bg-slate-50 dark:bg-[#101621] border border-slate-200 dark:border-[#243045] text-xs font-semibold text-slate-600 dark:text-slate-300 text-start">
                {lang === 'ar'
                  ? 'لا توجد أجهزة بلوتوث مقترنة — اقرن محول ELM327 من إعدادات بلوتوث الهاتف أولاً ثم اضغط «تحديث القائمة».'
                  : 'No paired Bluetooth devices found — pair your ELM327 adapter in Android Bluetooth Settings, then tap Refresh.'}
              </div>
            ) : (
              pairedObdDevices.map((dev) => {
                const isSelected = selectedObdDeviceId === dev.id && obdState === 'connected';
                return (
                  <button
                    key={dev.id}
                    type="button"
                    onClick={() => onConnectObdDevice(dev)}
                    className={`min-h-[54px] px-3.5 py-2 rounded-xl flex items-center justify-between gap-3 border transition-colors cursor-pointer ${
                      isSelected
                        ? 'bg-cyan-50 dark:bg-cyan-500/15 border-cyan-500 text-cyan-900 dark:text-cyan-200'
                        : 'bg-slate-50 dark:bg-[#101621] hover:bg-slate-100 dark:hover:bg-[#1B2435] border-slate-200 dark:border-[#243045] text-slate-900 dark:text-white'
                    }`}
                  >
                    <div className="flex items-center gap-2.5 min-w-0 text-start">
                      <BluetoothConnected className="w-5 h-5 text-sky-600 dark:text-cyan-400 shrink-0" />
                      <div className="min-w-0">
                        <div className="text-sm font-extrabold truncate">{dev.name}</div>
                        <div className="font-telemetry text-[11px] text-slate-500 dark:text-slate-400" dir="ltr">
                          {dev.mac} · {dev.protocol}
                        </div>
                      </div>
                    </div>
                    <span className="text-xs font-extrabold text-sky-600 dark:text-cyan-400 shrink-0">
                      {isSelected ? t.status.obdConnected : t.settings.obdScan}
                    </span>
                  </button>
                );
              })
            )}
          </div>

          {/* Auto-Reconnect + Live ELM327 PID Readout */}
          <div className="flex items-center justify-between gap-2 pt-2 border-t border-slate-200 dark:border-[#232F44]">
            <span className="text-xs font-bold text-slate-600 dark:text-slate-300">
              {t.settings.obdAutoReconnect}
            </span>
            <button
              type="button"
              onClick={onToggleAutoReconnect}
              className={`min-h-[36px] px-3 rounded-lg text-xs font-extrabold cursor-pointer ${
                autoReconnect
                  ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                  : 'bg-slate-200 dark:bg-[#232E42] text-slate-600 dark:text-slate-300'
              }`}
            >
              {autoReconnect ? 'ON' : 'OFF'}
            </button>
          </div>

          <div className="rounded-xl bg-slate-100 dark:bg-[#0D131F] border border-slate-200 dark:border-[#222D40] p-2.5">
            <div className="text-[11px] font-bold text-slate-500 dark:text-slate-400 mb-1.5">
              {t.settings.obdLivePids}
            </div>
            <div className="grid grid-cols-2 sm:grid-cols-5 gap-2 font-telemetry text-xs" dir="ltr">
              <div className="text-slate-800 dark:text-cyan-300">
                <span className="text-slate-400">010D:</span> {telemetry.rawPids.pid010D}
              </div>
              <div className="text-slate-800 dark:text-cyan-300">
                <span className="text-slate-400">010C:</span> {telemetry.rawPids.pid010C}
              </div>
              <div className="text-slate-800 dark:text-cyan-300">
                <span className="text-slate-400">0105:</span> {telemetry.rawPids.pid0105}
              </div>
              <div className="text-slate-800 dark:text-amber-400">
                <span className="text-slate-400">0111:</span> {telemetry.rawPids.pid0111}
              </div>
              <div className="text-slate-800 dark:text-emerald-400">
                <span className="text-slate-400">ATRV:</span> {telemetry.rawPids.atrv}
              </div>
            </div>
          </div>
        </section>

        {/* Card 4: Android Permissions, Incoming Call Test & Kotlin Export */}
        <section className="rounded-2xl bg-white dark:bg-[#151B26] border border-slate-300 dark:border-[#243045] p-4 flex flex-col justify-between gap-3">
          <div className="flex flex-col gap-2.5">
            <div className="flex items-center gap-2 text-base font-extrabold text-slate-900 dark:text-white">
              <ShieldCheck className="w-5 h-5 text-emerald-500 shrink-0" />
              <span>{t.settings.permissionsSection}</span>
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
              {permissions.map((perm) => (
                <div
                  key={perm.id}
                  className="p-2.5 rounded-xl bg-slate-50 dark:bg-[#101621] border border-slate-200 dark:border-[#233046] flex items-center justify-between gap-2"
                >
                  <div className="min-w-0 text-start">
                    <div className="text-xs font-extrabold text-slate-900 dark:text-white truncate">
                      {lang === 'ar' ? perm.titleAr : perm.titleEn}
                    </div>
                    <div className="text-[10px] font-semibold text-slate-500 dark:text-slate-400 truncate">
                      {lang === 'ar' ? perm.reasonAr : perm.reasonEn}
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() => onRequestPermission(perm.id)}
                    className={`min-h-[36px] px-2.5 rounded-lg text-xs font-extrabold shrink-0 cursor-pointer flex items-center gap-1 ${
                      perm.granted
                        ? 'bg-emerald-500/15 text-emerald-600 dark:text-emerald-400'
                        : 'bg-sky-600 text-white'
                    }`}
                  >
                    {perm.granted && <CheckCircle2 className="w-3.5 h-3.5" />}
                    <span>{perm.granted ? t.settings.granted : t.settings.request}</span>
                  </button>
                </div>
              ))}
            </div>
            {/* Default Call Routing & Anti-Force-Close Keep-Alive */}
            <div className="pt-2 border-t border-slate-200 dark:border-[#232F44] flex flex-wrap items-center justify-between gap-2">
              <div className="min-w-0 text-start">
                <div className="text-xs font-extrabold text-slate-900 dark:text-white">
                  {lang === 'ar' ? 'مسار المكالمات (منع إغلاق التطبيق)' : 'Call Routing (Anti-Force-Close)'}
                </div>
                <div className="text-[11px] font-semibold text-slate-500 dark:text-slate-400">
                  {lang === 'ar'
                    ? 'توجيه المكالمات عبر لوحة القيادة أو Android Auto دون إنهاء النظام للتطبيق'
                    : 'Keep dashboard alive via Foreground Overlay or hand off audio to Android Auto'}
                </div>
              </div>
              <div className="flex items-center gap-1 p-1 rounded-xl bg-slate-100 dark:bg-[#0E141F] border border-slate-200 dark:border-[#243045] shrink-0">
                <button
                  type="button"
                  onClick={() => onSetCallRoute('dashboard')}
                  className={`min-h-[38px] px-3 rounded-lg text-xs font-extrabold flex items-center gap-1.5 cursor-pointer transition-colors ${
                    callRoute === 'dashboard'
                      ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                      : 'text-slate-600 dark:text-slate-300'
                  }`}
                >
                  <Gauge className="w-3.5 h-3.5" />
                  <span>{lang === 'ar' ? 'لوحة القيادة' : 'Dashboard'}</span>
                </button>
                <button
                  type="button"
                  onClick={() => onSetCallRoute('android_auto')}
                  className={`min-h-[38px] px-3 rounded-lg text-xs font-extrabold flex items-center gap-1.5 cursor-pointer transition-colors ${
                    callRoute === 'android_auto'
                      ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                      : 'text-slate-600 dark:text-slate-300'
                  }`}
                >
                  <Smartphone className="w-3.5 h-3.5" />
                  <span>Android Auto</span>
                </button>
              </div>
            </div>
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-3 gap-2 pt-2 border-t border-slate-200 dark:border-[#232F44]">
            <button
              type="button"
              onClick={onOpenTutorial}
              className="min-h-[46px] px-3 rounded-xl bg-sky-600/15 dark:bg-cyan-500/15 hover:bg-sky-600/25 text-sky-800 dark:text-cyan-200 border border-sky-500/35 font-extrabold text-xs flex items-center justify-center gap-1.5 cursor-pointer active:scale-[0.98]"
            >
              <BookOpen className="w-4 h-4 shrink-0" />
              <span className="truncate">
                {lang === 'ar' ? 'شرح الإعداد الأول' : 'Setup Tutorial'}
              </span>
            </button>

            <button
              type="button"
              onClick={onOpenDiagnostics}
              className={`min-h-[46px] px-3 rounded-xl font-extrabold text-xs flex items-center justify-center gap-1.5 border cursor-pointer active:scale-[0.98] ${
                connectionIssueCount > 0
                  ? 'bg-amber-500 text-slate-950 border-amber-400'
                  : 'bg-amber-500/15 hover:bg-amber-500/25 text-amber-800 dark:text-amber-300 border-amber-500/35'
              }`}
            >
              <Wrench className="w-4 h-4 shrink-0" />
              <span className="truncate">
                {connectionIssueCount > 0
                  ? lang === 'ar'
                    ? `فحص الاتصال (${connectionIssueCount})`
                    : `Diagnostics (${connectionIssueCount})`
                  : lang === 'ar'
                  ? 'فحص الاتصال التلقائي'
                  : 'Auto-Diagnostics'}
              </span>
            </button>

            <button
              type="button"
              onClick={onSimulateNotification}
              className="min-h-[46px] px-3 rounded-xl bg-indigo-600 hover:bg-indigo-500 text-white font-extrabold text-xs flex items-center justify-center gap-1.5 cursor-pointer active:scale-[0.98]"
            >
              <Bell className="w-4 h-4 shrink-0" />
              <span className="truncate">
                {lang === 'ar' ? 'تجربة إشعار ورد صوتي' : 'Test Notification'}
              </span>
            </button>

            <button
              type="button"
              onClick={onPreviewTripSummary}
              className="min-h-[46px] px-3 rounded-xl bg-sky-600 dark:bg-cyan-500 hover:brightness-110 text-white dark:text-[#041018] font-extrabold text-xs flex items-center justify-center gap-1.5 cursor-pointer active:scale-[0.98]"
            >
              <Flag className="w-4 h-4 shrink-0" />
              <span className="truncate">{t.settings.testTripSummaryBtn}</span>
            </button>

            <button
              type="button"
              onClick={onSimulateIncomingCall}
              className="min-h-[46px] px-3 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white font-extrabold text-xs flex items-center justify-center gap-1.5 cursor-pointer active:scale-[0.98]"
            >
              <PhoneIncoming className="w-4 h-4 shrink-0" />
              <span className="truncate">{t.settings.testCallBtn}</span>
            </button>

            <button
              type="button"
              onClick={onOpenKotlinModal}
              className="min-h-[46px] px-3 rounded-xl bg-slate-900 dark:bg-[#1F2A3E] hover:bg-slate-800 dark:hover:bg-[#283650] text-white font-extrabold text-xs flex items-center justify-center gap-1.5 border border-slate-700 dark:border-cyan-500/35 cursor-pointer active:scale-[0.98]"
            >
              <Code2 className="w-4 h-4 shrink-0 text-cyan-400" />
              <span className="truncate">
                {lang === 'ar' ? 'تصدير مشروع APK' : 'Export APK Project'}
              </span>
            </button>
          </div>
        </section>
      </div>
    </div>
  );
};
