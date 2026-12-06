import { Badge } from "./Badge";
import { datasetKindInfo } from "../lib/dataset";

/**
 * Physical-meaning badge. Jena (°C proxy) is intentionally alarming: it is the
 * only kind that is not water and must never be mistaken for a water reading.
 */
export function DatasetKindBadge({ kind, className = "" }: { kind: string | null | undefined; className?: string }) {
  const info = datasetKindInfo(kind);
  const tone = info.tone === "water" ? "water" : info.tone === "river" ? "river" : "proxy";
  return (
    <Badge tone={tone} title={info.description} className={className} icon={info.proxy ? "⚠" : info.tone === "water" ? "◈" : "≈"}>
      {info.badge}
    </Badge>
  );
}

/** Measurement alerts are real violations; forecast alerts warn about the future. */
export function AlertSourceBadge({ source }: { source: "MEASUREMENT" | "FORECAST" | string }) {
  const forecast = source === "FORECAST";
  return (
    <Badge tone={forecast ? "warning" : "danger"} icon={forecast ? "◷" : "!"}>
      {forecast ? "Forecast warning" : "Measurement violation"}
    </Badge>
  );
}
