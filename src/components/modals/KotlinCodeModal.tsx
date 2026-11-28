import React, { useState } from 'react';
import { Check, Code2, Copy, Download, Package, X } from 'lucide-react';
import { AppLanguage } from '../../types/automotive';
import { KOTLIN_PROJECT_FILES } from '../../data/kotlinProjectFiles';
import { buildZipBlob, triggerZipDownload } from '../../utils/zipBuilder';

interface KotlinCodeModalProps {
  open: boolean;
  lang: AppLanguage;
  onClose: () => void;
}

export const KotlinCodeModal: React.FC<KotlinCodeModalProps> = ({ open, lang, onClose }) => {
  const [selectedId, setSelectedId] = useState(KOTLIN_PROJECT_FILES[0].id);
  const [copied, setCopied] = useState(false);
  const [downloaded, setDownloaded] = useState(false);

  if (!open) return null;

  const activeFile =
    KOTLIN_PROJECT_FILES.find((f) => f.id === selectedId) ?? KOTLIN_PROJECT_FILES[0];

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(activeFile.content);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      // Ignore clipboard API failure
    }
  };

  const handleDownloadAndroidZip = () => {
    const readmeContent = `# Proton Saga 2025 Cockpit — Android APK Build Guide

## Option 1: Build APK in Android Studio (1 Click)
1. Extract this ZIP archive.
2. Open the extracted folder in Android Studio (Ladybug or newer).
3. Wait for Gradle Sync, then click: Build -> Build Bundle(s) / APK(s) -> Build APK(s).
4. Install \`app/build/outputs/apk/debug/app-debug.apk\` onto your Android phone or Proton Saga head unit.

## Option 2: Build APK Automatically in the Cloud (No Android Studio Needed)
1. Upload the extracted folder to a GitHub repository.
2. Open the "Actions" tab -> run "Build Proton Saga 2025 Cockpit APK".
3. Download \`ProtonSaga2025Cockpit-debug-apk\` from the completed workflow artifacts.
`;

    const zipEntries = [
      { path: 'ProtonSaga2025Cockpit/README.md', content: readmeContent },
      ...KOTLIN_PROJECT_FILES.map((file) => ({
        path: `ProtonSaga2025Cockpit/${file.zipPath}`,
        content: file.content,
      })),
    ];

    const blob = buildZipBlob(zipEntries);
    triggerZipDownload(blob, 'ProtonSaga2025Cockpit-Android-APK-Project.zip');
    setDownloaded(true);
    window.setTimeout(() => setDownloaded(false), 2600);
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      className="fixed inset-0 z-50 bg-black/75 backdrop-blur-sm flex items-center justify-center p-3 sm:p-5"
    >
      <div className="w-full max-w-5xl h-[90vh] rounded-3xl bg-white dark:bg-[#111826] border border-slate-300 dark:border-[#26344C] shadow-2xl flex flex-col overflow-hidden">
        {/* Header */}
        <div className="px-4 py-3 border-b border-slate-200 dark:border-[#222E43] flex flex-wrap items-center justify-between gap-2.5 shrink-0">
          <div className="flex items-center gap-2.5 min-w-0">
            <Code2 className="w-5 h-5 text-sky-600 dark:text-cyan-400 shrink-0" />
            <h2 className="text-sm sm:text-base font-extrabold text-slate-900 dark:text-white truncate">
              {lang === 'ar'
                ? 'مشروع Android Kotlin & بناء ملف APK'
                : 'Android Kotlin Source & APK Build Package'}
            </h2>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={handleDownloadAndroidZip}
              className="min-h-[42px] px-4 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white font-extrabold text-xs flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
            >
              {downloaded ? <Check className="w-4 h-4" /> : <Download className="w-4 h-4" />}
              <span>
                {downloaded
                  ? lang === 'ar'
                    ? 'تم تنزيل حزمة المشروع!'
                    : 'Project ZIP Downloaded!'
                  : lang === 'ar'
                  ? 'تنزيل مشروع APK (.zip)'
                  : 'Download APK Project (.zip)'}
              </span>
            </button>

            <button
              type="button"
              onClick={handleCopy}
              className="min-h-[42px] px-3.5 rounded-xl bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018] font-extrabold text-xs flex items-center gap-1.5 cursor-pointer whitespace-nowrap"
            >
              {copied ? <Check className="w-4 h-4" /> : <Copy className="w-4 h-4" />}
              <span>
                {copied
                  ? lang === 'ar'
                    ? 'تم النسخ'
                    : 'Copied'
                  : lang === 'ar'
                  ? 'نسخ الملف'
                  : 'Copy File'}
              </span>
            </button>

            <button
              type="button"
              onClick={onClose}
              aria-label="Close"
              className="min-h-[42px] min-w-[42px] rounded-xl bg-slate-100 dark:bg-[#1B2537] text-slate-700 dark:text-slate-200 flex items-center justify-center cursor-pointer"
            >
              <X className="w-5 h-5" />
            </button>
          </div>
        </div>

        {/* Transparent APK Build Notice */}
        <div className="px-4 py-2.5 bg-sky-50 dark:bg-cyan-500/10 border-b border-sky-200 dark:border-cyan-500/25 flex items-center gap-2.5 text-start shrink-0">
          <Package className="w-4 h-4 text-sky-600 dark:text-cyan-400 shrink-0" />
          <p className="text-xs font-semibold text-slate-700 dark:text-slate-200 leading-relaxed">
            {lang === 'ar'
              ? 'بيئة المتصفح لا تحتوي على مترجم Android SDK لتوليد ملف .apk ثنائي مباشرة؛ اضغط «تنزيل مشروع APK (.zip)» ثم افتحه في Android Studio واضغط Build → Build APK(s)، أو ارفعه إلى GitHub ليبني ملف build-apk.yml تطبيق الـ APK تلقائياً.'
              : 'This web preview environment does not include the Android SDK compiler to emit a binary .apk directly. Click "Download APK Project (.zip)" to open in Android Studio (Build → Build APK(s)) or push to GitHub to auto-build app-debug.apk via the included build-apk.yml workflow.'}
          </p>
        </div>

        {/* Body Split */}
        <div className="flex-1 min-h-0 flex flex-col md:flex-row overflow-hidden">
          {/* File Selector List */}
          <aside className="md:w-72 shrink-0 border-b md:border-b-0 md:border-e border-slate-200 dark:border-[#222E43] p-2.5 flex md:flex-col gap-1.5 overflow-x-auto md:overflow-y-auto auto-scroll">
            {KOTLIN_PROJECT_FILES.map((file) => {
              const active = file.id === activeFile.id;
              return (
                <button
                  key={file.id}
                  type="button"
                  onClick={() => setSelectedId(file.id)}
                  className={`min-h-[46px] px-3 py-2 rounded-xl text-start shrink-0 transition-colors cursor-pointer border ${
                    active
                      ? 'bg-cyan-50 dark:bg-cyan-500/15 border-cyan-500 text-cyan-900 dark:text-cyan-200'
                      : 'bg-slate-50 dark:bg-[#151D2C] border-transparent text-slate-700 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-[#1C273B]'
                  }`}
                >
                  <div className="font-telemetry text-xs font-extrabold truncate" dir="ltr">
                    {file.fileName}
                  </div>
                  <div className="text-[11px] font-semibold text-slate-500 dark:text-slate-400 mt-0.5 line-clamp-2 hidden md:block">
                    {lang === 'ar' ? file.summaryAr : file.summaryEn}
                  </div>
                </button>
              );
            })}
          </aside>

          {/* Code Viewer */}
          <div className="flex-1 min-w-0 min-h-0 flex flex-col bg-[#0B0F17] text-slate-100 overflow-hidden">
            <div
              dir="ltr"
              className="px-4 py-2 bg-[#131A26] border-b border-[#222E43] font-telemetry text-xs text-cyan-300 truncate shrink-0"
            >
              {activeFile.path}
            </div>
            <pre
              dir="ltr"
              className="flex-1 overflow-auto auto-scroll p-4 font-telemetry text-xs leading-relaxed text-slate-200 select-text"
            >
              <code>{activeFile.content}</code>
            </pre>
          </div>
        </div>
      </div>
    </div>
  );
};
