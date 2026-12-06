import { describe, expect, it } from "vitest";

import { EMPTY_IMPORT, validateImport, type ImportDraft } from "../src/lib/import-validation";

function csvFile(name = "potomac.csv", size = 1024): File {
  return new File([new Uint8Array(size)], name);
}

const VALID: ImportDraft = {
  ...EMPTY_IMPORT,
  file: csvFile(),
  datasetName: "USGS Potomac River at Little Falls (01646500)",
  datasetKind: "RIVER_DISCHARGE",
  targetVariable: "Discharge (ft3/s)",
  unit: "ft³/s",
  frequency: "P1D",
};

describe("validateImport", () => {
  it("accepts a complete, well-formed draft", () => {
    expect(validateImport(VALID)).toEqual({});
  });

  it("reports every missing required field at once", () => {
    const errors = validateImport(EMPTY_IMPORT);
    expect(Object.keys(errors).sort()).toEqual(
      ["datasetKind", "datasetName", "file", "frequency", "targetVariable", "unit"].sort(),
    );
    expect(errors.file).toMatch(/CSV or JSON/);
    expect(errors.datasetKind).toMatch(/physical meaning/);
  });

  it("rejects unsupported extensions, empty and oversized files", () => {
    expect(validateImport({ ...VALID, file: csvFile("data.xlsx") }).file).toMatch(/\.csv and \.json/);
    expect(validateImport({ ...VALID, file: new File([], "empty.csv") }).file).toMatch(/empty/);
    const huge = csvFile("huge.csv", 26 * 1024 * 1024);
    expect(validateImport({ ...VALID, file: huge }).file).toMatch(/25 MB/);
    expect(validateImport({ ...VALID, file: csvFile("export.JSON") })).toEqual({});
  });

  it("enforces the API field limits (name ≤ 120, unit ≤ 40)", () => {
    expect(validateImport({ ...VALID, datasetName: "x".repeat(121) }).datasetName).toMatch(/120/);
    expect(validateImport({ ...VALID, unit: "u".repeat(41) }).unit).toMatch(/40/);
  });

  it("validates the optional ISO-8601 range and its order", () => {
    expect(validateImport({ ...VALID, startTime: "2020-01-01" }).startTime).toBeUndefined();
    expect(validateImport({ ...VALID, startTime: "January 1st" }).startTime).toMatch(/ISO-8601/);
    const reversed = validateImport({ ...VALID, startTime: "2021-01-01T00:00:00Z", endTime: "2020-01-01T00:00:00Z" });
    expect(reversed.endTime).toMatch(/not be before start/);
  });

  it("rejects an unknown dataset kind or frequency", () => {
    expect(validateImport({ ...VALID, datasetKind: "WATER" }).datasetKind).toBeDefined();
    expect(validateImport({ ...VALID, frequency: "PT5M" }).frequency).toBeDefined();
  });
});
