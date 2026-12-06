/**
 * Pure client-side validation for the import form. Kept free of React so it can
 * be unit-tested directly (tests/import-validation.test.ts).
 */

export type FrequencySlug = "PT15M" | "PT30M" | "PT1H" | "PT6H" | "P1D";
export type DatasetKindSlug = "WATER_CONSUMPTION" | "RIVER_DISCHARGE" | "METEOROLOGICAL_PROXY";

export const MAX_FILE_BYTES = 25 * 1024 * 1024; // spring.servlet.multipart.max-file-size

const FREQUENCIES = new Set<FrequencySlug>(["PT15M", "PT30M", "PT1H", "PT6H", "P1D"]);
const KINDS = new Set<DatasetKindSlug>(["WATER_CONSUMPTION", "RIVER_DISCHARGE", "METEOROLOGICAL_PROXY"]);
const ISO_INSTANT = /^\d{4}-\d{2}-\d{2}([T ]\d{2}:\d{2}(:\d{2}(\.\d+)?)?)?([zZ]|[+-]\d{2}:?\d{2})?$/;

export interface ImportDraft {
  file: File | null;
  datasetName: string;
  datasetKind: string;
  targetVariable: string;
  unit: string;
  frequency: string;
  source: string;
  startTime: string;
  endTime: string;
  allowDstGap: boolean;
  skipInvalidRows: boolean;
}

export type ImportErrors = Partial<Record<keyof ImportDraft, string>>;

export const EMPTY_IMPORT: ImportDraft = {
  file: null,
  datasetName: "",
  datasetKind: "",
  targetVariable: "",
  unit: "",
  frequency: "",
  source: "",
  startTime: "",
  endTime: "",
  allowDstGap: true,
  skipInvalidRows: false,
};

export function fileExtension(name: string): string {
  const index = name.lastIndexOf(".");
  return index >= 0 ? name.slice(index + 1).toLowerCase() : "";
}

export function validateImport(draft: ImportDraft): ImportErrors {
  const errors: ImportErrors = {};

  if (!draft.file) {
    errors.file = "Choose a CSV or JSON file to import.";
  } else {
    const ext = fileExtension(draft.file.name);
    if (ext !== "csv" && ext !== "json") errors.file = "Only .csv and .json files are accepted (the service parses UTF-8).";
    else if (draft.file.size === 0) errors.file = "The selected file is empty.";
    else if (draft.file.size > MAX_FILE_BYTES) errors.file = `The file exceeds the ${MAX_FILE_BYTES / 1024 / 1024} MB upload limit.`;
  }

  const name = draft.datasetName.trim();
  if (!name) errors.datasetName = "Dataset name is required — it identifies the dataset in the forecast registry.";
  else if (name.length > 120) errors.datasetName = "Dataset name must be at most 120 characters.";

  if (!KINDS.has(draft.datasetKind as DatasetKindSlug)) {
    errors.datasetKind = "Select the physical meaning of the data (the API rejects anything else).";
  }

  if (!draft.targetVariable.trim()) errors.targetVariable = "Target variable is required: it is the column the models predict.";

  const unit = draft.unit.trim();
  if (!unit) errors.unit = "Unit is required (for example m³, ft³/s or °C) — it is shown verbatim to operators.";
  else if (unit.length > 40) errors.unit = "Unit must be at most 40 characters.";

  if (!FREQUENCIES.has(draft.frequency as FrequencySlug)) errors.frequency = "Select the sampling frequency of the file.";

  if (draft.startTime && !ISO_INSTANT.test(draft.startTime.trim())) errors.startTime = "Start must be an ISO-8601 instant (for example 2020-01-01T00:00:00Z).";
  if (draft.endTime && !ISO_INSTANT.test(draft.endTime.trim())) errors.endTime = "End must be an ISO-8601 instant (for example 2020-12-31T23:59:00Z).";
  if (!errors.startTime && !errors.endTime && draft.startTime && draft.endTime) {
    const start = Date.parse(draft.startTime);
    const end = Date.parse(draft.endTime);
    if (Number.isFinite(start) && Number.isFinite(end) && start > end) errors.endTime = "End must not be before start.";
  }

  if (draft.source.trim().length > 500) errors.source = "Source must be at most 500 characters.";

  return errors;
}

export function hasErrors(errors: ImportErrors): boolean {
  return Object.keys(errors).length > 0;
}

/** Format a validation field key into a sentence-start label ("datasetName" → "Dataset name"). */
export function fieldLabel(field: string): string {
  const cleaned = field.replace(/([A-Z])/g, " $1").trim().toLowerCase();
  return cleaned.charAt(0).toUpperCase() + cleaned.slice(1);
}

/** Short human description of a file size for the drop zone. */
export function describeSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
}
