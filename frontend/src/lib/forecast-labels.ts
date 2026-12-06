import type { Series } from "../api/types";
import { datasetKey, DATASET_KEY_LABELS } from "./dataset";

/** Human label for the dataset key derived from a dataset name. */
export function selectedDatasetKeyLabel(datasetName: string | null | undefined): string {
  const key = datasetKey(datasetName);
  return key ? DATASET_KEY_LABELS[key] : "unrecognised (no model can forecast it)";
}

export function seriesLabel(series: Pick<Series, "variable" | "datasetName">): string {
  return `${series.variable} ? ${series.datasetName}`;
}
