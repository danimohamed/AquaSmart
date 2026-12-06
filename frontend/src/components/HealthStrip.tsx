import { Link } from "react-router-dom";

import { useHealth } from "../api/hooks";

type Status = "ok" | "degraded" | "down" | "unknown";

function dot(status: Status): { glyph: string; className: string } {
  switch (status) {
    case "ok":
      return { glyph: "●", className: "text-[var(--success)]" };
    case "degraded":
      return { glyph: "◐", className: "text-[var(--warning)]" };
    case "down":
      return { glyph: "○", className: "text-[var(--danger)]" };
    default:
      return { glyph: "◌", className: "text-[var(--text-subtle)]" };
  }
}

function fromActuator(result: PromiseSettledResult<{ status?: string }>): { status: Status; detail: string } {
  if (result.status === "rejected") return { status: "down", detail: "unreachable" };
  const value = result.value?.status ?? "unknown";
  if (value === "UP") return { status: "ok", detail: "UP" };
  if (value === "DOWN") return { status: "down", detail: "DOWN" };
  return { status: "degraded", detail: value.toUpperCase() };
}

export interface HealthStripProps {
  /** Render without the outer surface (inside another card). */
  bare?: boolean;
}

/** One-line dependency strip shown on the dashboard. */
export function HealthStrip({ bare = false }: HealthStripProps) {
  const health = useHealth();
  const items: { label: string; status: Status; detail: string }[] = [];
  if (health.isLoading) {
    items.push({ label: "measurement", status: "unknown", detail: "checking" }, { label: "forecast", status: "unknown", detail: "checking" }, { label: "alert", status: "unknown", detail: "checking" });
  } else if (health.error) {
    items.push({ label: "health", status: "unknown", detail: "unavailable" });
  } else if (health.data) {
    const m = fromActuator(health.data.measurement);
    items.push({ label: "measurement", ...m });
    if (health.data.forecast.status === "rejected") {
      items.push({ label: "forecast", status: "down", detail: "unreachable" });
      items.push({ label: "ai-inference", status: "unknown", detail: "unknown" });
    } else {
      const forecast = health.data.forecast.value;
      const ai = forecast.aiInference;
      const aiStatus: Status = ai.status === "ok" ? "ok" : ai.status === "degraded" ? "degraded" : "down";
      items.push({ label: "forecast", status: "ok", detail: `${forecast.predictions.total} predictions` });
      items.push({ label: "ai-inference", status: aiStatus, detail: ai.modelsAvailable !== undefined ? `${ai.modelsAvailable} models` : ai.error ?? ai.status });
    }
    items.push({ label: "alert", ...fromActuator(health.data.alert) });
  }
  return (
    <div className={`${bare ? "" : "surface "}flex flex-wrap items-center gap-x-5 gap-y-2 px-4 py-2.5 text-xs`}>
      <span className="font-semibold uppercase tracking-[0.08em] text-[var(--text-muted)]">Dependencies</span>
      {items.map((item) => {
        const style = dot(item.status);
        return (
          <span key={item.label} className="inline-flex items-center gap-1.5">
            <span aria-hidden="true" className={style.className}>
              {style.glyph}
            </span>
            <span className="font-medium text-[var(--text)]">{item.label}</span>
            <span className="text-[var(--text-muted)]">{item.detail}</span>
          </span>
        );
      })}
      <Link to="/health" className="link ml-auto text-xs">
        Details
      </Link>
    </div>
  );
}
