/**
 * Typed DTOs mirroring the Java records of measurement-, forecast- and
 * alert-service and the FastAPI ai-inference registry. Only the fields the UI
 * consumes are declared; unknown JSON fields are ignored by design.
 */

export type DatasetKind = "WATER_CONSUMPTION" | "RIVER_DISCHARGE" | "METEOROLOGICAL_PROXY";
export type FrequencySlug = "PT15M" | "PT30M" | "PT1H" | "PT6H" | "P1D";
export type InputSourceSlug = "SERIES" | "REFERENCE_SNAPSHOT" | "REFERENCE_LIVE" | "EXPLICIT";
export type PredictionStatusSlug = "PENDING" | "COMPLETED" | "FAILED";
export type AlertStatusSlug = "ACTIVE" | "ACKNOWLEDGED" | "RESOLVED";
export type SeveritySlug = "INFO" | "WARNING" | "CRITICAL";
export type MetricSlug = "MEASUREMENT" | "FORECAST";
export type EventSourceSlug = "MEASUREMENT" | "FORECAST";
export type DirectionSlug = "ABOVE" | "BELOW";
export type ModelName = "LSTM" | "TCN";

/** Spring `PageResponse<T>` (common module). */
export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  first: boolean;
  last: boolean;
}

/** Shared `ApiError` body of every service. */
export interface ApiErrorBody {
  timestamp?: string;
  status?: number;
  error?: string;
  code?: string;
  message?: string;
  path?: string;
  details?: Record<string, unknown> | null;
  violations?: { field?: string; message?: string; rejectedValue?: unknown }[] | null;
}

// ---------------------------------------------------------------- measurement
export interface Series {
  id: string;
  datasetId: string;
  datasetName: string;
  datasetDescription: string | null;
  datasetSource: string | null;
  datasetKind: DatasetKind;
  datasetKindLabel: string;
  proxy: boolean;
  waterConsumption: boolean;
  variable: string;
  unit: string;
  frequency: FrequencySlug;
  target: boolean;
  observationCount: number;
  startAt: string | null;
  endAt: string | null;
  valueMin: number | null;
  valueMax: number | null;
  valueMean: number | null;
  valueStddev: number | null;
  skippedRows: number;
  createdAt: string | null;
  updatedAt: string | null;
}

export interface Dataset {
  id: string;
  name: string;
  description: string | null;
  source: string | null;
  series: Series[];
}

export interface MeasurementRow {
  id: number;
  timestamp: string;
  value: number;
  features: Record<string, number>;
}

export interface ObservationWindow {
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  first: boolean;
  last: boolean;
  frequency: FrequencySlug;
  unit: string;
  referenceTimestamp: string | null;
  featureOrder: string[];
  content: MeasurementRow[];
}

export interface SeriesPoint {
  timestamp: string;
  value: number;
}

export interface SeriesStatistics {
  seriesId: string;
  variable: string;
  unit: string;
  from: string | null;
  to: string | null;
  count: number;
  firstObservation: string | null;
  lastObservation: string | null;
  min: number | null;
  max: number | null;
  mean: number | null;
  stddev: number | null;
  median: number | null;
  p05: number | null;
  p95: number | null;
  latest: SeriesPoint[];
}

export interface ImportViolation {
  line: number;
  field: string;
  message: string;
}

export interface ImportedSeries {
  id: string;
  variable: string;
  unit: string;
  target: boolean;
  observationCount: number;
  startAt: string | null;
  endAt: string | null;
  valueMin: number | null;
  valueMax: number | null;
  valueMean: number | null;
  valueStddev: number | null;
}

export interface ImportResult {
  importJobId: string;
  datasetId: string;
  datasetName: string;
  datasetKind: DatasetKind;
  format: string;
  targetVariable: string;
  unit: string;
  frequency: FrequencySlug;
  totalRows: number;
  insertedRows: number;
  skippedRows: number;
  startAt: string | null;
  endAt: string | null;
  series: ImportedSeries[];
  skipped: ImportViolation[];
}

/** Multipart fields of `POST /api/data/import` (all strings except the file). */
export interface ImportForm {
  file: File;
  datasetName: string;
  datasetKind: DatasetKind;
  targetVariable: string;
  unit: string;
  frequency: FrequencySlug;
  source?: string;
  startTime?: string;
  endTime?: string;
  allowDstGap: boolean;
  skipInvalidRows: boolean;
}

// ------------------------------------------------------------------- forecast
export interface PredictionValue {
  step: number;
  forecastAt: string;
  predicted: number;
  actual: number | null;
}

export interface PredictionHistoryUsed {
  source: string;
  count: number;
  liveRowsAdded: number | null;
  note: string | null;
}

export interface Prediction {
  id: string;
  seriesId: string;
  datasetKey: string | null;
  datasetKind: DatasetKind | null;
  model: string;
  modelVersion: string | null;
  modelId: string | null;
  sequenceLength: number;
  horizon: number;
  status: PredictionStatusSlug;
  target: string | null;
  unit: string | null;
  historyStartAt: string | null;
  historyEndAt: string | null;
  forecastStartAt: string | null;
  forecastEndAt: string | null;
  inputSource: InputSourceSlug;
  inferenceLatencyMs: number | null;
  totalLatencyMs: number | null;
  errorCode: string | null;
  errorMessage: string | null;
  createdAt: string | null;
  values: PredictionValue[];
  historyUsed: PredictionHistoryUsed | null;
}

export interface PredictionRequest {
  seriesId: string;
  model: ModelName;
  modelId?: string | null;
  sequenceLength: number;
  horizon: 1;
  inputSource: InputSourceSlug;
}

export interface ComparisonPoint {
  step: number;
  forecastAt: string;
  predicted: number | null;
  actual: number | null;
  error: number | null;
}

export interface Comparison {
  predictionId: string;
  seriesId: string;
  model: string;
  modelVersion: string | null;
  target: string;
  unit: string;
  comparedPoints: number;
  missingActualPoints: number;
  mae: number | null;
  rmse: number | null;
  mape: number | null;
  points: ComparisonPoint[];
}

export interface ModelVersion {
  id: string;
  modelId: string;
  name: string;
  datasetKey: string;
  datasetName: string;
  datasetKind: DatasetKind;
  architecture: string;
  sequenceLength: number;
  horizon: number;
  features: string[];
  target: string;
  unit: string;
  scalerKind: string;
  scalerMean: number[];
  scalerScale: number[];
  version: string;
  servedBy: string;
  /** The raw metrics JSON string mirrored from the ai-inference registry. */
  metrics: string | null;
  trainedAt: string | null;
  registeredAt: string | null;
}

export interface ForecastHealth {
  service: string;
  timestamp: string;
  modelsRegistered: number;
  aiInference: { status: string; modelsAvailable?: number; version?: string; error?: string };
  measurement: { status: string; seriesCount?: number; error?: string };
  predictions: { total: number; completed: number; failed: number };
  instance?: string;
}

// ---------------------------------------------------------------------- alert
export interface AlertRule {
  id: string;
  seriesId: string;
  seriesLabel: string | null;
  datasetKind: DatasetKind;
  metric: MetricSlug;
  eventSource: EventSourceSlug;
  upperWarning: number | null;
  upperCritical: number | null;
  lowerWarning: number | null;
  lowerCritical: number | null;
  severity: SeveritySlug;
  sustainedPoints: number;
  unit: string;
  evaluationIntervalMinutes: number | null;
  notifyConsole: boolean;
  notifyWebhook: string | null;
  notifyEmail: string | null;
  enabled: boolean;
  createdAt: string | null;
  updatedAt: string | null;
}

export interface AlertRuleRequest {
  seriesId: string;
  seriesLabel?: string | null;
  datasetKind: DatasetKind;
  metric: MetricSlug;
  eventSource?: EventSourceSlug | null;
  upperWarning?: number | null;
  upperCritical?: number | null;
  lowerWarning?: number | null;
  lowerCritical?: number | null;
  severity?: SeveritySlug | null;
  sustainedPoints?: number | null;
  unit: string;
  evaluationIntervalMinutes?: number | null;
  notifyConsole?: boolean | null;
  notifyWebhook?: string | null;
  notifyEmail?: string | null;
  enabled?: boolean | null;
}

export interface Alert {
  id: string;
  ruleId: string;
  seriesId: string;
  seriesLabel: string | null;
  datasetKind: DatasetKind;
  predictionId: string | null;
  severity: SeveritySlug;
  status: AlertStatusSlug;
  metric: MetricSlug;
  eventSource: EventSourceSlug;
  direction: DirectionSlug;
  thresholdValue: number;
  observedValue: number;
  unit: string;
  eventAt: string;
  model: string | null;
  modelVersion: string | null;
  message: string;
  firstOccurredAt: string | null;
  occurrences: number;
  acknowledgedAt: string | null;
  acknowledgedBy: string | null;
  resolvedAt: string | null;
  createdAt: string | null;
}

export interface AlertSummary {
  active: number;
  acknowledged: number;
  resolved: number;
  criticalActive: number;
  warningActive: number;
  latest: Alert[];
  lastAlertAt: string | null;
}

export interface NotificationRecord {
  id: string;
  channel: string;
  recipient: string | null;
  status: string;
  detail: string | null;
  createdAt: string | null;
}

// --------------------------------------------------------------- ai-inference
export interface ReferenceInfo {
  dataset: string;
  dataset_name: string;
  kind: string;
  is_proxy: boolean;
  is_water_consumption: boolean;
  target: string;
  target_unit: string;
  frequency: string;
  step_minutes: number;
  feature_order: string[];
  units: Record<string, string>;
  available: boolean;
  rows: number | null;
  start: string | null;
  end: string | null;
  live_source: { available: boolean; kind?: string; reason?: string; site_id?: string; note?: string | null };
  live_cache?: { age_minutes: number | null; max_age_minutes: number; available: boolean } | null;
  timestamp: string;
}

export interface ActuatorHealth {
  status: string;
  components?: Record<string, { status: string; details?: Record<string, unknown> }>;
}
