import type { ReactNode } from "react";

type Tone = "neutral" | "water" | "river" | "proxy" | "success" | "warning" | "danger" | "info";

const TONES: Record<Tone, string> = {
  neutral: "border-[var(--border-strong)] bg-[var(--bg-subtle)] text-[var(--text-muted)]",
  water: "border-teal-600/50 bg-[var(--accent-soft)] text-[var(--accent-soft-text)]",
  river: "border-sky-600/50 bg-sky-100 text-sky-900 dark:border-sky-400/40 dark:bg-sky-950 dark:text-sky-100",
  proxy: "border-amber-600/50 bg-[var(--warning-soft)] text-[var(--warning-text)]",
  success: "border-transparent bg-[var(--success-soft)] text-[var(--success-text)]",
  warning: "border-transparent bg-[var(--warning-soft)] text-[var(--warning-text)]",
  danger: "border-transparent bg-[var(--danger-soft)] text-[var(--danger-text)]",
  info: "border-transparent bg-[var(--info-soft)] text-[var(--info-text)]",
};

export interface BadgeProps {
  children: ReactNode;
  tone?: Tone;
  /** Optional leading glyph; never the only carrier of meaning. */
  icon?: ReactNode;
  title?: string;
  className?: string;
}

export function Badge({ children, tone = "neutral", icon, title, className = "" }: BadgeProps) {
  return (
    <span
      title={title}
      className={`inline-flex max-w-full items-center gap-1 rounded-full border px-2 py-0.5 text-[11px] font-medium leading-5 whitespace-nowrap ${TONES[tone]} ${className}`}
    >
      {icon ? <span aria-hidden="true">{icon}</span> : null}
      <span className="truncate">{children}</span>
    </span>
  );
}
