import { Link } from "react-router-dom";

import type { Alert } from "../api/types";
import { alertHeadline, SEVERITY_ROW, SEVERITY_STYLE, severityClass, STATUS_STYLE, statusClass } from "../lib/alert-style";
import { formatDate } from "../lib/datetime";
import { formatExact } from "../lib/format";
import { AlertSourceBadge } from "./KindBadge";

function severityGlyph(severity: Alert["severity"]): string {
  switch (severity) {
    case "CRITICAL":
      return "▲";
    case "WARNING":
      return "◆";
    default:
      return "●";
  }
}

/** One alert as a compact, readable row. Source and severity are always words. */
export function AlertRow({ alert, dense = false }: { alert: Alert; dense?: boolean }) {
  const sev = severityClass(alert.severity);
  const status = statusClass(alert.status);
  return (
    <li className={`rounded-xl border bg-[var(--bg-elevated)] px-4 ${dense ? "py-2.5" : "py-3"} ${SEVERITY_ROW[sev]}`}>
      <div className="flex flex-wrap items-center gap-2">
        <span className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[11px] font-semibold ${SEVERITY_STYLE[sev]}`}>
          <span aria-hidden="true">{severityGlyph(alert.severity)}</span>
          {alert.severity}
        </span>
        <AlertSourceBadge source={alert.eventSource} />
        <span className={`rounded-full border px-2 py-0.5 text-[11px] font-medium ${STATUS_STYLE[status]}`}>{alert.status}</span>
        <span className="ml-auto text-xs text-[var(--text-muted)]">{formatDate(alert.eventAt)}</span>
      </div>
      <p className="mt-1.5 text-sm text-[var(--text)]">{alert.message}</p>
      <p className="mt-0.5 text-xs text-[var(--text-muted)]">{alertHeadline(alert)}</p>
      <div className="mt-1.5 flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-[var(--text-subtle)]">
        <span>{alert.seriesLabel ?? `Series ${alert.seriesId.slice(0, 8)}`}</span>
        <span>
          threshold {formatExact(alert.thresholdValue)} / observed {formatExact(alert.observedValue)} {alert.unit}
        </span>
        {alert.occurrences > 1 ? <span>{alert.occurrences}× occurred</span> : null}
        {alert.model ? (
          <span>
            {alert.model}
            {alert.modelVersion ? ` · ${alert.modelVersion}` : ""}
          </span>
        ) : null}
        {alert.predictionId ? (
          <Link className="link" to={`/predictions/${alert.predictionId}`}>
            Open forecast
          </Link>
        ) : null}
      </div>
    </li>
  );
}
