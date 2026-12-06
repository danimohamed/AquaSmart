import { useId, type ReactNode } from "react";

export type CalloutTone = "info" | "warning" | "danger" | "success";

const TONES: Record<CalloutTone, { wrap: string; icon: string; glyph: string }> = {
  info: { wrap: "bg-[var(--info-soft)] text-[var(--info-text)] border-[var(--accent)]/30", icon: "text-[var(--accent)]", glyph: "i" },
  success: { wrap: "bg-[var(--success-soft)] text-[var(--success-text)] border-[var(--success)]/40", icon: "text-[var(--success)]", glyph: "✓" },
  warning: { wrap: "bg-[var(--warning-soft)] text-[var(--warning-text)] border-[var(--warning)]/40", icon: "text-[var(--warning)]", glyph: "!" },
  danger: { wrap: "bg-[var(--danger-soft)] text-[var(--danger-text)] border-[var(--danger)]/40", icon: "text-[var(--danger)]", glyph: "×" },
};

export interface CalloutProps {
  tone?: CalloutTone;
  title?: ReactNode;
  children?: ReactNode;
  role?: "status" | "alert" | "note";
  className?: string;
}

/** Inline, non-modal message (validation summary, result summary, warnings). */
export function Callout({ tone = "info", title, children, role = "status", className = "" }: CalloutProps) {
  const style = TONES[tone];
  const titleId = useId();
  return (
    <div
      role={role}
      aria-labelledby={title ? titleId : undefined}
      className={`flex gap-3 rounded-xl border px-4 py-3 text-sm ${style.wrap} ${className}`}
    >
      <span aria-hidden="true" className={`mt-0.5 inline-flex h-5 w-5 shrink-0 items-center justify-center rounded-full border border-current text-[11px] font-bold ${style.icon}`}>
        {style.glyph}
      </span>
      <div className="min-w-0 space-y-1">
        {title ? (
          <p id={titleId} className="font-semibold">
            {title}
          </p>
        ) : null}
        {children ? <div className="leading-relaxed">{children}</div> : null}
      </div>
    </div>
  );
}
