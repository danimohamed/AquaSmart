import type { Alert, AlertStatusSlug, SeveritySlug } from "../api/types";

/**
 * Alert presentation rules. Codes are stable strings so they can be asserted in
 * tests and reused by the drawer, the tables and the dashboard.
 */

export type SeverityClass = "info" | "warning" | "critical";
export type SourceClass = "measurement" | "forecast";
export type StatusClass = "active" | "acknowledged" | "resolved";

export function severityClass(severity: SeveritySlug | string | null | undefined): SeverityClass {
  switch (severity) {
    case "CRITICAL":
      return "critical";
    case "WARNING":
      return "warning";
    default:
      return "info";
  }
}

export function sourceClass(source: Alert["eventSource"] | string | null | undefined): SourceClass {
  return source === "FORECAST" ? "forecast" : "measurement";
}

export function statusClass(status: AlertStatusSlug | string | null | undefined): StatusClass {
  switch (status) {
    case "ACKNOWLEDGED":
      return "acknowledged";
    case "RESOLVED":
      return "resolved";
    default:
      return "active";
  }
}

/** Tailwind classes for a severity chip, always paired with the severity word. */
export const SEVERITY_STYLE: Record<SeverityClass, string> = {
  info: "bg-[var(--info-soft)] text-[var(--info-text)] border-[var(--accent)]/30",
  warning: "bg-[var(--warning-soft)] text-[var(--warning-text)] border-[var(--warning)]/40",
  critical: "bg-[var(--danger-soft)] text-[var(--danger-text)] border-[var(--danger)]/40",
};

export const STATUS_STYLE: Record<StatusClass, string> = {
  active: "bg-[var(--danger-soft)] text-[var(--danger-text)] border-[var(--danger)]/40",
  acknowledged: "bg-[var(--warning-soft)] text-[var(--warning-text)] border-[var(--warning)]/40",
  resolved: "bg-[var(--success-soft)] text-[var(--success-text)] border-[var(--success)]/40",
};

/** Row emphasis for alert lists: full outline by severity, source kept in a chip. */
export const SEVERITY_ROW: Record<SeverityClass, string> = {
  info: "border-[var(--border)]",
  warning: "border-[var(--warning)]/45",
  critical: "border-[var(--danger)]/55",
};

export function severityLabel(severity: SeveritySlug | string | null | undefined): string {
  return (severity ?? "INFO").toUpperCase();
}

/** Operator-facing sentence: a violation is present vs a value is predicted. */
export function alertHeadline(alert: Pick<Alert, "eventSource" | "direction" | "unit" | "observedValue" | "thresholdValue" | "severity">): string {
  const side = alert.direction === "BELOW" ? "below" : "above";
  if (alert.eventSource === "FORECAST") {
    return `Forecast ${alert.severity === "CRITICAL" ? "critically" : ""} ${side} threshold: ${alert.observedValue} ${alert.unit} predicted against ${alert.thresholdValue} ${alert.unit}`.replace(/\s+/g, " ");
  }
  return `Measured value ${side} threshold: ${alert.observedValue} ${alert.unit} vs ${alert.thresholdValue} ${alert.unit}`;
}
