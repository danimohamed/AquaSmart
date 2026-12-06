import { describe, expect, it } from "vitest";

import type { ModelVersion, Series } from "../src/api/types";
import {
  applyChoice,
  availableModelNames,
  availableWindows,
  EMPTY_SELECTION,
  isInputSourceAvailable,
  resolveModelVersion,
  validateSelection,
  type ForecastSelectionState,
  type SelectionContext,
} from "../src/lib/forecast-selection";

function series(id: string, datasetName: string, variable = "Consumption"): Series {
  return {
    id,
    datasetId: "d-" + id,
    datasetName,
    datasetDescription: null,
    datasetSource: null,
    datasetKind: datasetName.includes("Jena") ? "METEOROLOGICAL_PROXY" : datasetName.includes("USGS") ? "RIVER_DISCHARGE" : "WATER_CONSUMPTION",
    datasetKindLabel: "",
    proxy: datasetName.includes("Jena"),
    waterConsumption: false,
    variable,
    unit: "m³",
    frequency: "PT1H",
    target: true,
    observationCount: 100,
    startAt: null,
    endAt: null,
    valueMin: null,
    valueMax: null,
    valueMean: null,
    valueStddev: null,
    skippedRows: 0,
    createdAt: null,
    updatedAt: null,
  };
}

function model(datasetKey: string, name: "LSTM" | "TCN", sequenceLength: number): ModelVersion {
  return {
    id: `${datasetKey}-${name}-${sequenceLength}`,
    modelId: `${name.toLowerCase()}-${datasetKey}-seq${sequenceLength}-v1`,
    name,
    datasetKey,
    datasetName: datasetKey,
    datasetKind: datasetKey === "instructor" ? "WATER_CONSUMPTION" : datasetKey === "usgs" ? "RIVER_DISCHARGE" : "METEOROLOGICAL_PROXY",
    architecture: "",
    sequenceLength,
    horizon: 1,
    features: [],
    target: "",
    unit: "",
    scalerKind: "standard",
    scalerMean: [],
    scalerScale: [],
    version: "1.0.0",
    servedBy: "",
    metrics: null,
    trainedAt: null,
    registeredAt: null,
  };
}

const KIT = series("kit-1", "Hourly Water Demand of a Mixed District (KIT / Siemens AG)");
const USGS = series("usgs-1", "USGS NWIS — Potomac River at Little Falls (01646500)", "Discharge (ft3/s)");
const JENA = series("jena-1", "Jena Climate (MPI-BGC)", "T (degC)");

const MODELS: ModelVersion[] = [
  model("instructor", "LSTM", 24),
  model("instructor", "LSTM", 48),
  model("instructor", "TCN", 48),
  model("usgs", "LSTM", 48),
  model("usgs", "TCN", 72),
  model("jena", "TCN", 24),
];

function context(selected: Series | null): SelectionContext {
  return { series: selected, models: MODELS };
}

describe("forecast selection", () => {
  it("offers only the model names deployed for the series dataset", () => {
    expect(availableModelNames(KIT, MODELS)).toEqual(["LSTM", "TCN"]);
    expect(availableModelNames(USGS, MODELS)).toEqual(["LSTM", "TCN"]);
    expect(availableModelNames(JENA, MODELS)).toEqual(["TCN"]);
    expect(availableModelNames(series("x", "Reservoir level"), MODELS)).toEqual([]);
  });

  it("offers only the windows trained for the chosen model", () => {
    const state: ForecastSelectionState = { ...EMPTY_SELECTION, seriesId: KIT.id, model: "LSTM" };
    expect(availableWindows(state, context(KIT))).toEqual([24, 48]);
    expect(availableWindows({ ...state, model: "TCN" }, context(KIT))).toEqual([48]);
    expect(availableWindows({ ...state, model: null }, context(KIT))).toEqual([]);
  });

  it("restricts live reference input to USGS datasets", () => {
    expect(isInputSourceAvailable("REFERENCE_LIVE", USGS)).toBe(true);
    expect(isInputSourceAvailable("REFERENCE_LIVE", KIT)).toBe(false);
    expect(isInputSourceAvailable("REFERENCE_LIVE", JENA)).toBe(false);
    expect(isInputSourceAvailable("REFERENCE_SNAPSHOT", KIT)).toBe(true);
    expect(isInputSourceAvailable("SERIES", null)).toBe(true);
  });

  it("auto-selects a valid model, window and model version when a series is chosen", () => {
    const { state, notes } = applyChoice(EMPTY_SELECTION, { seriesId: KIT.id }, context(null), KIT);
    expect(state.model).toBe("LSTM");
    expect(state.sequenceLength).toBe(48);
    expect(resolveModelVersion(state, context(KIT))?.modelId).toBe("lstm-instructor-seq48-v1");
    expect(notes).toEqual([]);
  });

  it("keeps a window when it stays trained and resets it when it does not", () => {
    const onKit = applyChoice(EMPTY_SELECTION, { seriesId: KIT.id }, context(null), KIT).state;
    // LSTM(48) -> TCN: 48 exists for instructor TCN, so nothing is reset.
    const toTcn = applyChoice({ ...onKit, model: "TCN" }, { model: "TCN" }, context(KIT));
    expect(toTcn.state.sequenceLength).toBe(48);
    expect(toTcn.notes).toEqual([]);
    // A 24-step window does not exist for instructor TCN (only 48): reset + note.
    const from24 = applyChoice({ ...onKit, model: "LSTM", sequenceLength: 24 }, { model: "TCN" }, context(KIT));
    expect(from24.state.sequenceLength).toBe(48);
    expect(from24.notes.join(" ")).toMatch(/Window reset to 48/);
    // Switching to USGS with TCN/48: USGS TCN only has 72 -> reset to the available window.
    const toUsgs = applyChoice({ ...onKit, model: "TCN", sequenceLength: 48 }, { seriesId: USGS.id }, context(KIT), USGS);
    expect(toUsgs.state.sequenceLength).toBe(72);
    expect(toUsgs.notes.join(" ")).toMatch(/closest available window|Window reset/);
  });

  it("drops the live source when switching to a non-USGS series", () => {
    const liveOnUsgs: ForecastSelectionState = {
      seriesId: USGS.id,
      model: "LSTM",
      sequenceLength: 48,
      inputSource: "REFERENCE_LIVE",
    };
    const { state, notes } = applyChoice(liveOnUsgs, { seriesId: KIT.id }, context(USGS), KIT);
    expect(state.inputSource).toBe("SERIES");
    expect(notes.join(" ")).toMatch(/USGS/);
  });

  it("refuses to select the live source for a non-USGS series", () => {
    const base: ForecastSelectionState = { ...EMPTY_SELECTION, seriesId: KIT.id, model: "LSTM", sequenceLength: 48 };
    const { state, notes } = applyChoice(base, { inputSource: "REFERENCE_LIVE" }, context(KIT));
    expect(state.inputSource).toBe("SERIES");
    expect(notes.join(" ")).toMatch(/requires a USGS/);
  });

  it("validates an incomplete selection with actionable messages", () => {
    const errors = validateSelection(EMPTY_SELECTION, context(null));
    expect(errors.seriesId).toBeDefined();
    expect(errors.model).toBeDefined();
    expect(errors.sequenceLength).toBeDefined();
    expect(validateSelection({ ...EMPTY_SELECTION, seriesId: USGS.id, model: "TCN", sequenceLength: 72 }, context(USGS))).toEqual({});
  });

  it("rejects datasets whose name maps to no trained key", () => {
    const unknown = series("res-1", "Reservoir level sensor #4");
    const errors = validateSelection({ seriesId: unknown.id, model: "LSTM", sequenceLength: 48, inputSource: "SERIES" }, context(unknown));
    expect(errors.seriesId).toMatch(/not one of the trained keys/);
    // No model of another dataset's key is ever offered for an unknown dataset.
    expect(availableModelNames(unknown, MODELS)).toEqual([]);
    expect(resolveModelVersion({ seriesId: unknown.id, model: "LSTM", sequenceLength: 48, inputSource: "SERIES" }, context(unknown))).toBeNull();
  });
});
