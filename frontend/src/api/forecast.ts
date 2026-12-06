import { http } from "./client";
import { API_PREFIX } from "../lib/api-config";
import type {
  Comparison,
  ForecastHealth,
  InputSourceSlug,
  ModelVersion,
  PageResponse,
  Prediction,
  PredictionRequest,
  PredictionStatusSlug,
  ReferenceInfo,
} from "./types";

const base = API_PREFIX.forecast;

export type PredictionSort = "createdAt,desc" | "createdAt,asc" | "totalLatencyMs,desc" | "inferenceLatencyMs,desc";

export interface PredictionListParams {
  seriesId?: string;
  status?: PredictionStatusSlug | "";
  model?: string;
  dataset?: string;
  from?: string;
  to?: string;
  page?: number;
  size?: number;
  sort?: PredictionSort;
}

export const forecastApi = {
  listPredictions: (params: PredictionListParams, signal?: AbortSignal) =>
    http.get<PageResponse<Prediction>>(`${base}/api/predictions`, {
      query: {
        seriesId: params.seriesId,
        status: params.status || undefined,
        model: params.model?.trim() || undefined,
        dataset: params.dataset?.trim() || undefined,
        from: params.from,
        to: params.to,
        page: params.page ?? 0,
        size: params.size ?? 20,
        sort: params.sort ?? "createdAt,desc",
      },
      signal,
    }),

  prediction: (id: string, signal?: AbortSignal) => http.get<Prediction>(`${base}/api/predictions/${id}`, { signal }),

  comparison: (id: string, signal?: AbortSignal) =>
    http.get<Comparison>(`${base}/api/predictions/${id}/comparison`, { signal }),

  createPrediction: (body: PredictionRequest, signal?: AbortSignal) =>
    http.post<Prediction>(`${base}/api/predictions`, body, { signal, timeoutMs: 90_000 }),

  models: (signal?: AbortSignal) => http.get<ModelVersion[]>(`${base}/api/models`, { signal }),

  model: (id: string, signal?: AbortSignal) => http.get<ModelVersion>(`${base}/api/models/${id}`, { signal }),

  /** Aggregated dependency health (ai-inference + measurement + prediction counters). */
  health: (signal?: AbortSignal) => http.get<ForecastHealth>(`${base}/api/health`, { signal }),

  actuatorHealth: (signal?: AbortSignal) =>
    http.get<{ status: string }>(`${base}/actuator/health`, { signal }),

  /** Reference timeline metadata of a dataset (proxied from ai-inference). */
  reference: (dataset: string, signal?: AbortSignal) =>
    http.get<ReferenceInfo>(`${base}/api/reference/${dataset}`, { signal }),
};

export function buildPredictionRequest(input: {
  seriesId: string;
  model: "LSTM" | "TCN";
  modelId?: string | null;
  sequenceLength: number;
  inputSource: InputSourceSlug;
}): PredictionRequest {
  return {
    seriesId: input.seriesId,
    model: input.model,
    modelId: input.modelId ?? null,
    sequenceLength: input.sequenceLength,
    horizon: 1,
    inputSource: input.inputSource,
  };
}
