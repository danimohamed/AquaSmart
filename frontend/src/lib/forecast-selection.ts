import type { InputSourceSlug, ModelName, ModelVersion, Series } from "../api/types";
import { datasetKey } from "./dataset";
import { modelsForSeries } from "./models";

/**
 * Pure selection logic of the forecasting workspace. Extracted from the page so
 * it can be unit-tested without rendering (tests/forecast-selection.test.ts).
 */

export const WINDOWS = [24, 48, 72] as const;
export type WindowSize = (typeof WINDOWS)[number];

export const INPUT_SOURCES: {
  value: InputSourceSlug;
  title: string;
  description: string;
  needsUsgs?: boolean;
}[] = [
  { value: "SERIES", title: "Series history", description: "The last window rows stored for this series." },
  { value: "REFERENCE_SNAPSHOT", title: "Reference snapshot", description: "Bundled reference series of the model's dataset." },
  { value: "REFERENCE_LIVE", title: "Reference + live (USGS)", description: "Snapshot extended with live NWIS daily values.", needsUsgs: true },
];

export interface ForecastSelectionState {
  seriesId: string | null;
  model: ModelName | null;
  sequenceLength: WindowSize | null;
  inputSource: InputSourceSlug;
}

export interface SelectionContext {
  series: Series | null;
  models: ModelVersion[];
}

export const EMPTY_SELECTION: ForecastSelectionState = {
  seriesId: null,
  model: null,
  sequenceLength: null,
  inputSource: "SERIES",
};

/** Dataset key of the selected series ("instructor" | "usgs" | "jena" | null). */
export function selectedDatasetKey(series: Series | null): "instructor" | "usgs" | "jena" | null {
  return series ? datasetKey(series.datasetName) : null;
}

/** Model names that actually exist for the series' dataset. */
export function availableModelNames(series: Series | null, models: ModelVersion[]): ModelName[] {
  const key = selectedDatasetKey(series);
  const pool = modelsForSeries(models, key);
  const names = new Set(pool.map((model) => model.name));
  return (["LSTM", "TCN"] as const).filter((name) => names.has(name));
}

/** Windows available for the chosen model on the series' dataset. */
export function availableWindows(state: ForecastSelectionState, context: SelectionContext): WindowSize[] {
  const key = selectedDatasetKey(context.series);
  if (!state.model) return [];
  return modelsForSeries(context.models, key)
    .filter((model) => model.name === state.model)
    .map((model) => model.sequenceLength as WindowSize)
    .filter((value, index, all) => WINDOWS.includes(value) && all.indexOf(value) === index)
    .sort((a, b) => a - b);
}

/** Whether the live reference input is offered (USGS datasets only). */
export function isInputSourceAvailable(source: InputSourceSlug, series: Series | null): boolean {
  if (source === "REFERENCE_LIVE") return selectedDatasetKey(series) === "usgs";
  return true;
}

/** The registry model matching model + window for the series dataset. */
export function resolveModelVersion(state: ForecastSelectionState, context: SelectionContext): ModelVersion | null {
  const key = selectedDatasetKey(context.series);
  return (
    modelsForSeries(context.models, key).find(
      (model) => model.name === state.model && model.sequenceLength === state.sequenceLength,
    ) ?? null
  );
}

/**
 * Apply a user choice, resetting dependants that became impossible.
 * Returns the next state plus human-readable notes explaining each reset.
 */
export function applyChoice(
  state: ForecastSelectionState,
  patch: Partial<ForecastSelectionState>,
  context: SelectionContext,
  nextSeries: Series | null = context.series,
): { state: ForecastSelectionState; notes: string[] } {
  const notes: string[] = [];
  const next: ForecastSelectionState = { ...state, ...patch };
  const series = patch.seriesId !== undefined ? nextSeries : context.series;
  const working: SelectionContext = { ...context, series };

  if (patch.seriesId !== undefined) {
    const names = availableModelNames(series, context.models);
    if (next.model && !names.includes(next.model)) {
      notes.push(
        names.length
          ? `${next.model} is not deployed for this dataset; switched to ${names[0]}.`
          : "No deployable model exists for this dataset's key.",
      );
      next.model = names[0] ?? null;
    }
    if (!next.model && names.length > 0) next.model = names[0];
    const windows = availableWindows(next, working);
    if (next.sequenceLength && !windows.includes(next.sequenceLength)) {
      notes.push("The chosen window is not trained for this model; picked 48 steps or the closest available window.");
      next.sequenceLength = windows.includes(48) ? 48 : (windows[0] ?? null);
    }
    if (!next.sequenceLength && windows.length > 0) next.sequenceLength = windows.includes(48) ? 48 : windows[0];
    if (!isInputSourceAvailable(next.inputSource, series)) {
      notes.push("Live reference input is only available for USGS datasets; switched to the series history.");
      next.inputSource = "SERIES";
    }
  }

  if (patch.model !== undefined) {
    const windows = availableWindows(next, working);
    if (next.sequenceLength && !windows.includes(next.sequenceLength)) {
      next.sequenceLength = windows.includes(48) ? 48 : (windows[0] ?? null);
      notes.push(`Window reset to ${next.sequenceLength} — ${patch.model} has no model for the previous window.`);
    } else if (!next.sequenceLength && windows.length) {
      next.sequenceLength = windows.includes(48) ? 48 : windows[0];
    }
  }

  if (patch.inputSource !== undefined && !isInputSourceAvailable(next.inputSource, series)) {
    notes.push("Live reference input requires a USGS dataset; choose a USGS series first.");
    next.inputSource = state.inputSource;
  }

  return { state: next, notes };
}

export interface ForecastFormErrors {
  seriesId?: string;
  model?: string;
  sequenceLength?: string;
  inputSource?: string;
  general?: string;
}

/** Validation before calling the forecast service. */
export function validateSelection(state: ForecastSelectionState, context: SelectionContext): ForecastFormErrors {
  const errors: ForecastFormErrors = {};
  if (!state.seriesId) errors.seriesId = "Choose the measurement series to forecast.";
  else if (context.series && !selectedDatasetKey(context.series)) {
    errors.seriesId = "This dataset is not one of the trained keys (jena, usgs, instructor), so no model can forecast it.";
  }
  if (!state.model) errors.model = "Choose LSTM or TCN.";
  if (!state.sequenceLength) errors.sequenceLength = "Choose the input window (24, 48 or 72 steps).";
  if (state.model && state.seriesId && !errors.seriesId && !resolveModelVersion(state, context)) {
    errors.general = "No deployed model version matches this dataset, model and window.";
  }
  if (!isInputSourceAvailable(state.inputSource, context.series)) {
    errors.inputSource = "Live reference input is only available for USGS datasets.";
  }
  return errors;
}

export function selectionIsComplete(state: ForecastSelectionState, context: SelectionContext): boolean {
  return Object.keys(validateSelection(state, context)).length === 0;
}
