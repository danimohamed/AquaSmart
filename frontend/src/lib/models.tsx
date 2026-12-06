import { Link } from "react-router-dom";

import type { ModelVersion } from "../api/types";

/** Parse the registry metrics JSON string into numbers (never re-compute). */
export function parseMetrics(metrics: string | null | undefined): { mae?: number; rmse?: number; r2?: number } {
  if (!metrics) return {};
  try {
    const raw = JSON.parse(metrics) as Record<string, unknown>;
    const pick = (key: string): number | undefined => {
      const value = raw[key];
      if (typeof value === "number" && Number.isFinite(value)) return value;
      return undefined;
    };
    return { mae: pick("mae"), rmse: pick("rmse"), r2: pick("r2") };
  } catch {
    return {};
  }
}

export function modelsForSeries(models: ModelVersion[], datasetKey: string | null): ModelVersion[] {
  if (!datasetKey) return [];
  return models
    .filter((model) => model.datasetKey === datasetKey)
    .sort((a, b) => (a.name === b.name ? a.sequenceLength - b.sequenceLength : a.name.localeCompare(b.name)));
}

export const SEQUENCE_LENGTHS = [24, 48, 72] as const;

export function modelBadgeLabel(model: ModelVersion): string {
  return `${model.name} · ${model.datasetKey} · window ${model.sequenceLength}`;
}

/** Inline link to the model registry filtered by its key. */
export function ModelLink({ model }: { model: Pick<ModelVersion, "modelId"> }) {
  return (
    <Link className="link font-mono text-xs" to={`/models?highlight=${encodeURIComponent(model.modelId)}`}>
      {model.modelId}
    </Link>
  );
}
