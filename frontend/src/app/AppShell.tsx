import { session, signOut } from "../session";
import { useEffect, useState } from "react";
import { Outlet, useLocation } from "react-router-dom";

import { useAlertSummary } from "../api/hooks";
import { NAV_ITEMS, MobileTabBar, Sidebar } from "./Sidebar";
import { ThemeToggle } from "../components/ThemeToggle";

/** Announce route changes for screen readers. */
function RouteAnnouncer() {
  const location = useLocation();
  const [text, setText] = useState("");
  useEffect(() => {
    const match = NAV_ITEMS.find((item) => (item.to === "/" ? location.pathname === "/" : location.pathname.startsWith(item.to)));
    setText(match ? `Navigated to ${match.label}` : "Navigated");
  }, [location.pathname]);
  return (
    <p className="sr-only" role="status" aria-live="polite">
      {text}
    </p>
  );
}

function pageTitle(pathname: string): string {
  if (pathname === "/") return "Overview";
  const match = NAV_ITEMS.find((item) => item.to !== "/" && pathname.startsWith(item.to));
  return match?.label ?? "AquaSmart";
}

export function AppShell() {
  const location = useLocation();
  const summary = useAlertSummary();
  const activeAlerts = summary.data?.active ?? null;
  const [drawerOpen, setDrawerOpen] = useState(false);

  useEffect(() => {
    setDrawerOpen(false);
  }, [location.pathname]);

  const footer = (
    <span>
      Data stays on the AquaSmart network. Units are shown exactly as reported by each service.
    </span>
  );

  return (
    <div className="min-h-dvh bg-[var(--bg)] text-[var(--text)]">
      <a
        href="#main"
        className="sr-only focus:not-sr-only focus:fixed focus:left-3 focus:top-3 focus:z-50 focus:rounded-lg focus:bg-[var(--accent)] focus:px-3 focus:py-2 focus:text-sm focus:font-semibold focus:text-[var(--accent-contrast)]"
      >
        Skip to content
      </a>
      <div className="mx-auto flex min-h-dvh w-full max-w-[1600px]">
        <aside className="sticky top-0 hidden h-dvh w-60 shrink-0 border-r border-[var(--border)] bg-[var(--bg-elevated)] lg:block">
          <Sidebar activeAlerts={activeAlerts} footer={footer} />
        </aside>

        <div className="flex min-w-0 flex-1 flex-col">
          <header className="sticky top-0 z-20 border-b border-[var(--border)] bg-[var(--bg)]/95 backdrop-blur supports-[backdrop-filter]:bg-[var(--bg)]/80">
            <div className="flex items-center gap-3 px-4 py-3 sm:px-6">
              <button
                type="button"
                className="inline-flex h-9 w-9 items-center justify-center rounded-lg border border-[var(--border-strong)] text-[var(--text-muted)] lg:hidden"
                aria-label="Open navigation menu"
                aria-expanded={drawerOpen}
                aria-controls="mobile-navigation"
                onClick={() => setDrawerOpen((open) => !open)}
              >
                <span aria-hidden="true">≡</span>
              </button>
              <div className="min-w-0 flex-1">
                <p className="truncate text-sm font-semibold text-[var(--text)]">{pageTitle(location.pathname)}</p>
                <p className="hidden text-xs text-[var(--text-muted)] sm:block">
                  AquaSmart — measurements, one-step forecasts and threshold alerts
                </p>
              </div>
              <a href="/health" aria-label="System health" className="hidden items-center gap-1.5 rounded-full border border-[var(--border)] px-2.5 py-1 text-[11px] font-medium text-[var(--text-muted)] hover:text-[var(--text)] sm:inline-flex">
                <span aria-hidden="true">◉</span> System health
              </a>
              <a href="/activity" className="text-xs font-semibold">Activity</a>
              <button className="cursor-pointer rounded-lg border border-[var(--border)] px-3 py-2 text-xs" onClick={signOut}>
                Sign out <span className="hidden sm:inline">· {session()?.username}</span>
              </button>
              <ThemeToggle />
            </div>
          </header>

          {drawerOpen ? (
            <div id="mobile-navigation" className="border-b border-[var(--border)] bg-[var(--bg-elevated)] lg:hidden">
              <Sidebar activeAlerts={activeAlerts} footer={footer} />
            </div>
          ) : null}

          <main id="main" tabIndex={-1} className="flex-1 px-4 py-6 sm:px-6 lg:px-8">
            <RouteAnnouncer />
            <Outlet />
          </main>

          <div className="sticky bottom-0 z-20 lg:hidden">
            <MobileTabBar activeAlerts={activeAlerts} />
          </div>
        </div>
      </div>
    </div>
  );
}
