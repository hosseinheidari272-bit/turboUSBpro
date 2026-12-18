import React, { useEffect, useState } from 'react';

type Lang = 'fa' | 'en';

export const App: React.FC = () => {
  const [lang, setLang] = useState<Lang>('fa');
  const isFa = lang === 'fa';

  useEffect(() => {
    document.documentElement.lang = isFa ? 'fa' : 'en';
    document.documentElement.dir = isFa ? 'rtl' : 'ltr';
  }, [isFa]);

  return (
    <main className="min-h-screen bg-[#090D14] text-[#F1F5F9] flex items-center justify-center px-4 py-10">
      <section className="w-full max-w-2xl rounded-2xl border border-[#223047] bg-[#101724] p-6 sm:p-8 shadow-2xl space-y-6">
        <header className="flex items-start justify-between gap-4 border-b border-[#223047] pb-5">
          <div className="space-y-1.5">
            <div className="flex items-center gap-2.5">
              <h1 className="text-xl sm:text-2xl font-bold tracking-tight text-[#F1F5F9]">
                TurboUSB Pro
              </h1>
              <span className="font-mono-tnum rounded-md border border-[#10B981]/40 bg-[#0B382A] px-2 py-0.5 text-xs font-semibold text-[#10B981]">
                v5.7.0
              </span>
            </div>
            <p className="text-sm text-[#94A3B8]">
              {isFa
                ? 'کدهای کامل اندروید و ویندوز آماده دریافت (Export ZIP)'
                : 'Android & Windows Companion Codebase Ready for Export'}
            </p>
          </div>

          <button
            type="button"
            onClick={() => setLang((prev) => (prev === 'fa' ? 'en' : 'fa'))}
            className="shrink-0 rounded-xl border border-[#223047] bg-[#151E2F] px-3.5 py-2 text-xs font-semibold text-[#F1F5F9] hover:border-[#0EA5E9] transition-colors cursor-pointer"
          >
            {isFa ? 'EN' : 'فارسی'}
          </button>
        </header>

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3.5">
          <div className="rounded-xl border border-[#223047] bg-[#151E2F] p-4 space-y-1.5">
            <p className="text-xs font-semibold text-[#0EA5E9]">
              {isFa ? 'پل بومی ویندوز (IOCP Async)' : 'Windows Native Bridge (IOCP)'}
            </p>
            <p className="text-xs text-[#94A3B8] leading-relaxed">
              {isFa
                ? 'پشتیبانی کامل چندرشته‌ای غیرمسدودکننده + کانال اختصاصی DNS (:53) و ۴ کانال موازی UDP.'
                : 'Non-blocking BeginReceive/BeginSend TCP relay with Express DNS (:53) + 4 parallel bulk-UDP lanes.'}
            </p>
          </div>

          <div className="rounded-xl border border-[#223047] bg-[#151E2F] p-4 space-y-1.5">
            <p className="text-xs font-semibold text-[#10B981]">
              {isFa ? 'کارت شبکه مجازی Wintun (MTU 1280)' : 'Wintun Virtual Card (MTU 1280)'}
            </p>
            <p className="text-xs text-[#94A3B8] leading-relaxed">
              {isFa
                ? 'تنظیم خودکار بافر ۲ مگابایتی tun2socks و MTU 1280 برای باز شدن فوری گوگل، یوتیوب و Proton VPN.'
                : '2 MB netstack auto-tuning buffers and fragmentation-free MTU 1280 for Chrome, YouTube, and Proton VPN.'}
            </p>
          </div>

          <div className="rounded-xl border border-[#223047] bg-[#151E2F] p-4 space-y-1.5">
            <p className="text-xs font-semibold text-[#8B5CF6]">
              {isFa ? 'موتور اندروید (حالت منصفانه + دولایه)' : 'Android Engine (Fair-Share + Double VPN)'}
            </p>
            <p className="text-xs text-[#94A3B8] leading-relaxed">
              {isFa
                ? 'افزایش بافر پایه به 64KB/512KB تا 256KB/1MB و جهش سریع دنده برای مصرف همزمان گوشی و لپ‌تاپ.'
                : 'Upgraded 64KB/512KB baseline scaling to 256KB/1MB with instant upshift and zero-copy UDP-Mux pooling.'}
            </p>
          </div>

          <div className="rounded-xl border border-[#223047] bg-[#151E2F] p-4 space-y-1.5">
            <p className="text-xs font-semibold text-[#F59E0B]">
              {isFa ? 'ساختار پوشه‌ها برای اجرا' : 'Export Folder Paths'}
            </p>
            <p className="font-mono-tnum text-xs text-[#CBD5E1] leading-relaxed" dir="ltr">
              WINDOWS_LOCAL/ • APK_READY_TO_INSTALL/ • app/
            </p>
          </div>
        </div>

        <footer className="rounded-xl border border-[#223047]/80 bg-[#090D14]/60 px-4 py-3 text-xs text-[#94A3B8] leading-relaxed">
          {isFa
            ? 'پس از Export ZIP، پوشه را جایگزین قبلی کنید و در ویندوز فایل TurboUSB_Windows.bat را اجرا نمایید.'
            : 'After exporting the workspace ZIP, extract it over your local folder and run TurboUSB_Windows.bat on Windows.'}
        </footer>
      </section>
    </main>
  );
};

export default App;
