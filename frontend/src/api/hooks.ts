import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";

import { measurementApi, type SeriesSort } from "./measurement";
import { forecastApi, type PredictionListParams } from "./forecast";
import { alertApi, type AlertListParams } from "./alert";
import { queryKeys } from "./query-keys";
import { STALE } from "../lib/api-config";
import type {
  AlertRuleRequest,
  DatasetKind,
  InputSourceSlug,
  ModelName,
} from "./types";

// ------------------------------------------------------------------ series
export interface SeriesListFilters {
  search?: string;
  kind?: DatasetKind | "";
  dataset?: string;
  onlyTargets?: boolean;
  page?: number;
  size?: number;
  sort?: SeriesSort;
}

export function useSeriesList(filters: SeriesListFilters) {
  return useQuery({
    queryKey: queryKeys.series.list(filters as Record<string, unknown>),
    queryFn: ({ signal }) => measurementApi.listSeries(filters, signal),
    placeholderData: keepPreviousData,
    staleTime: STALE.list,
  });
}

/** Every series, page by page (used by pickers and KPI cards). Bounded at 500. */
export function useAllSeries(enabled = true) {
  return useQuery({
    queryKey: queryKeys.series.list({ all: true }),
    queryFn: async () => {
      const first = await measurementApi.listSeries({ page: 0, size: 500, sort: "createdAt,desc" });
      return first.content;
    },
    enabled,
    staleTime: STALE.catalog,
  });
}

export function useDatasets() {
  return useQuery({
    queryKey: queryKeys.series.datasets,
    queryFn: ({ signal }) => measurementApi.datasets(signal),
    staleTime: STALE.catalog,
  });
}

export function useSeries(id: string | undefined) {
  return useQuery({
    queryKey: queryKeys.series.detail(id ?? ""),
    queryFn: ({ signal }) => measurementApi.series(id as string, signal),
    enabled: Boolean(id),
    staleTime: STALE.list,
  });
}

export function useSeriesStatistics(id: string | undefined, range: { from?: string; to?: string } = {}) {
  return useQuery({
    queryKey: queryKeys.series.statistics(id ?? "", range as Record<string, unknown>),
    queryFn: ({ signal }) => measurementApi.statistics(id as string, { ...range, latest: 0 }, signal),
    enabled: Boolean(id),
    placeholderData: keepPreviousData,
  });
}

export function useObservations(
  id: string | undefined,
  params: { page?: number; size?: number; sort?: "observedAt,asc" | "observedAt,desc" },
) {
  return useQuery({
    queryKey: queryKeys.series.observations(id ?? "", params as Record<string, unknown>),
    queryFn: ({ signal }) => measurementApi.observations(id as string, params, signal),
    enabled: Boolean(id),
    placeholderData: keepPreviousData,
  });
}

export function useObservationWindow(id: string | undefined, size: number) {
  return useQuery({
    queryKey: queryKeys.series.window(id ?? "", size),
    queryFn: ({ signal }) => measurementApi.window(id as string, size, signal),
    enabled: Boolean(id),
    placeholderData: keepPreviousData,
  });
}

// -------------------------------------------------------------- predictions
export function usePredictions(params: PredictionListParams, enabled = true) {
  return useQuery({
    queryKey: queryKeys.predictions.list(params as Record<string, unknown>),
    queryFn: ({ signal }) => forecastApi.listPredictions(params, signal),
    placeholderData: keepPreviousData,
    enabled,
    staleTime: STALE.list,
  });
}

export function usePrediction(id: string | undefined) {
  return useQuery({
    queryKey: queryKeys.predictions.detail(id ?? ""),
    queryFn: ({ signal }) => forecastApi.prediction(id as string, signal),
    enabled: Boolean(id),
  });
}

export function useComparison(id: string | undefined) {
  return useQuery({
    queryKey: queryKeys.predictions.comparison(id ?? ""),
    queryFn: ({ signal }) => forecastApi.comparison(id as string, signal),
    enabled: Boolean(id),
    retry: (failureCount, error) =>
      // 409 = prediction not completed: retrying cannot help.
      (error as { status?: number }).status === 409 ? false : failureCount < 1,
  });
}

export interface RunPredictionInput {
  seriesId: string;
  model: ModelName;
  modelId: string | null;
  sequenceLength: number;
  inputSource: InputSourceSlug;
}

export function useCreatePrediction() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: RunPredictionInput) =>
      forecastApi.createPrediction({
        seriesId: input.seriesId,
        model: input.model,
        modelId: input.modelId,
        sequenceLength: input.sequenceLength,
        horizon: 1,
        inputSource: input.inputSource,
      }),
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: queryKeys.predictions.all });
      void client.invalidateQueries({ queryKey: queryKeys.alerts.all });
    },
  });
}

// ------------------------------------------------------------------- models
export function useModels() {
  return useQuery({
    queryKey: queryKeys.models.all,
    queryFn: ({ signal }) => forecastApi.models(signal),
    staleTime: STALE.catalog,
  });
}

// ------------------------------------------------------------------- alerts
export function useAlertSummary() {
  return useQuery({
    queryKey: queryKeys.alerts.summary,
    queryFn: ({ signal }) => alertApi.summary(signal),
    staleTime: STALE.live,
  });
}

export function useAlerts(params: AlertListParams, enabled = true) {
  return useQuery({
    queryKey: queryKeys.alerts.list(params as Record<string, unknown>),
    queryFn: ({ signal }) => alertApi.listAlerts(params, signal),
    placeholderData: keepPreviousData,
    enabled,
    staleTime: STALE.list,
  });
}

export function useAlertNotifications(alertId: string | null) {
  return useQuery({
    queryKey: queryKeys.alerts.notifications(alertId ?? ""),
    queryFn: ({ signal }) => alertApi.notifications(alertId as string, signal),
    enabled: Boolean(alertId),
  });
}

export function useAcknowledgeAlert() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (id: string) => alertApi.acknowledge(id),
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: queryKeys.alerts.all });
    },
  });
}

export function useAlertRules(datasetKind?: string) {
  return useQuery({
    queryKey: queryKeys.alerts.rules(datasetKind),
    queryFn: ({ signal }) => alertApi.listRules(datasetKind, signal),
    staleTime: STALE.list,
  });
}

export function useSaveAlertRule() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: { id?: string; body: AlertRuleRequest }) =>
      input.id ? alertApi.updateRule(input.id, input.body) : alertApi.createRule(input.body),
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: queryKeys.alerts.all });
    },
  });
}

export function useToggleAlertRule() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: { id: string; enabled: boolean }) => alertApi.setRuleEnabled(input.id, input.enabled),
    onSuccess: () => {
      void client.invalidateQueries({ queryKey: queryKeys.alerts.all });
    },
  });
}

// ------------------------------------------------------------------- health
export function useHealth() {
  return useQuery({
    queryKey: queryKeys.health.all,
    queryFn: async ({ signal }) => {
      const [measurement, forecast, alert] = await Promise.allSettled([
        measurementApi.actuatorHealth(signal),
        forecastApi.health(signal),
        alertApi.actuatorHealth(signal),
      ]);
      return { measurement, forecast, alert };
    },
    staleTime: STALE.live,
    refetchInterval: 30_000,
  });
}

export function useReference(dataset: string | undefined) {
  return useQuery({
    queryKey: queryKeys.reference.dataset(dataset ?? ""),
    queryFn: ({ signal }) => forecastApi.reference(dataset as string, signal),
    enabled: Boolean(dataset),
    staleTime: STALE.catalog,
    retry: false,
  });
}
