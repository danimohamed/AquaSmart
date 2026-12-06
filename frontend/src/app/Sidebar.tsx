import { NavLink } from "react-router-dom";
import type { ReactNode } from "react";

export interface NavItem {
  to: string;
  label: string;
  icon: string;
  description: string;
  /** Not rendered in the mobile tab bar (kept in the drawer). */
  group: "operate" | "govern";
}

export const NAV_ITEMS: NavItem[] = [
  { to: "/", label: "Overview", icon: "◎", description: "Operational summary", group: "operate" },
  { to: "/series", label: "Series", icon: "≋", description: "Measurement catalogue", group: "operate" },
  { to: "/forecast", label: "Forecast", icon: "⌁", description: "Run a one-step forecast", group: "operate" },
  { to: "/predictions", label: "Predictions", icon: "▤", description: "Forecast archive", group: "operate" },
  { to: "/alerts", label: "Alerts", icon: "!", description: "Rules and alert history", group: "operate" },
  { to: "/import", label: "Import", icon: "⇪", description: "Upload a measurement file", group: "govern" },
  { to: "/models", label: "Models", icon: "⌗", description: "Model registry", group: "govern" },
  { to: "/health", label: "Health", icon: "+", description: "Dependencies and readiness", group: "govern" },
];

const ITEM_BASE =
  "group flex items-center gap-3 rounded-lg px-3 py-2 text-sm transition-colors focus-visible:outline-2 focus-visible:outline-offset-2";

function itemClass({ isActive }: { isActive: boolean }): string {
  return isActive
    ? `${ITEM_BASE} bg-[var(--accent-soft)] font-semibold text-[var(--accent-soft-text)]`
    : `${ITEM_BASE} text-[var(--text-muted)] hover:bg-[var(--bg-subtle)] hover:text-[var(--text)]`;
}

export function Sidebar({ activeAlerts, footer }: { activeAlerts?: number | null; footer?: ReactNode }) {
  return (
    <div className="flex h-full flex-col">
      <div className="px-4 pb-3 pt-5">
        <p className="text-lg font-semibold tracking-tight text-[var(--text)]">
          Aqua<span className="text-[var(--accent)]">Smart</span>
        </p>
        <p className="text-[11px] uppercase tracking-[0.14em] text-[var(--text-subtle)]">water resource forecasting</p>
      </div>
      <nav aria-label="Sections" className="flex-1 space-y-6 overflow-y-auto px-3 py-2">
        {(["operate", "govern"] as const).map((group) => (
          <div key={group}>
            <p className="px-3 pb-1.5 text-[10px] font-semibold uppercase tracking-[0.14em] text-[var(--text-subtle)]">
              {group === "operate" ? "Operate" : "Govern"}
            </p>
            <ul className="space-y-0.5">
              {NAV_ITEMS.filter((item) => item.group === group).map((item) => (
                <li key={item.to}>
                  <NavLink to={item.to} end={item.to === "/"} className={itemClass} title={item.description}>
                    <span aria-hidden="true" className="w-4 text-center text-base text-[var(--accent)]">
                      {item.icon}
                    </span>
                    <span className="flex-1">{item.label}</span>
                    {item.to === "/alerts" && activeAlerts ? (
                      <span
                        className="tabular rounded-full bg-[var(--danger-soft)] px-1.5 text-[11px] font-semibold text-[var(--danger-text)]"
                        aria-label={`${activeAlerts} active alerts`}
                      >
                        {activeAlerts}
                      </span>
                    ) : null}
                  </NavLink>
                </li>
              ))}
            </ul>
          </div>
        ))}
      </nav>
      {footer ? <div className="border-t border-[var(--border)] px-4 py-3 text-[11px] leading-relaxed text-[var(--text-subtle)]">{footer}</div> : null}
    </div>
  );
}

export function MobileTabBar({ activeAlerts }: { activeAlerts?: number | null }) {
  const primary = NAV_ITEMS.filter((item) => ["/", "/series", "/forecast", "/alerts"].includes(item.to));
  return (
    <nav aria-label="Quick sections" className="border-t border-[var(--border)] bg-[var(--bg-elevated)]">
      <ul className="grid grid-cols-4">
        {primary.map((item) => (
          <li key={item.to}>
            <NavLink
              to={item.to}
              end={item.to === "/"}
              className={({ isActive }) =>
                `relative flex flex-col items-center gap-0.5 py-2 text-[11px] ${isActive ? "font-semibold text-[var(--accent)]" : "text-[var(--text-muted)]"}`
              }
            >
              <span aria-hidden="true" className="text-lg leading-none">
                {item.icon}
              </span>
              {item.label}
              {item.to === "/alerts" && activeAlerts ? (
                <span className="tabular absolute right-4 top-0.5 rounded-full bg-[var(--danger-soft)] px-1 text-[10px] text-[var(--danger-text)]">
                  {activeAlerts}
                </span>
              ) : null}
            </NavLink>
          </li>
        ))}
      </ul>
    </nav>
  );
}
