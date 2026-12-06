import type { ReactNode } from "react";

export interface StatTileProps {
  label: string;
  value: ReactNode;
  unit?: string | null;
  hint?: ReactNode;
  /** Small visual emphasis, conveyed by text too. */
  tone?: "neutral" | "danger" | "warning" | "success";
  icon?: ReactNode;
  footer?: ReactNode;
  className?: string;
}

const TONE_TEXT: Record<NonNullable<StatTileProps["tone"]>, string> = {
  neutral: "text-[var(--text)]",
  danger: "text-[var(--danger)]",
  warning: "text-[var(--warning)]",
  success: "text-[var(--success)]",
};

/** KPI card. Values always come from an API response or an explicit "unavailable". */
export function StatTile({ label, value, unit, hint, tone = "neutral", icon, footer, className = "" }: StatTileProps) {
  return (
    <div className={`surface flex min-w-0 flex-col gap-1 px-4 py-4 ${className}`}>
      <div className="flex items-center justify-between gap-2">
        <p className="text-[11px] font-semibold uppercase tracking-[0.08em] text-[var(--text-muted)]">{label}</p>
        {icon ? (
          <span aria-hidden="true" className="text-[var(--text-subtle)]">
            {icon}
          </span>
        ) : null}
      </div>
      <p className={`tabular text-2xl font-semibold leading-tight ${TONE_TEXT[tone]}`}>
        {value}
        {unit ? <span className="ml-1.5 text-sm font-medium text-[var(--text-muted)]">{unit}</span> : null}
      </p>
      {hint ? <p className="text-xs text-[var(--text-muted)]">{hint}</p> : null}
      {footer}
    </div>
  );
}

/** Placeholder value used whenever the API failed or did not provide a number. */
export function Unavailable({ reason }: { reason?: string | null }) {
  return (
    <span
      className="inline-flex items-baseline gap-1.5 text-base font-medium text-[var(--text-subtle)]"
      title={reason ?? undefined}
    >
      <span aria-hidden="true">⊘</span>
      <span>unavailable</span>
      {reason ? <span className="text-xs">· {reason}</span> : null}
    </span>
  );
}
