import { http } from "./client";
import { API_PREFIX } from "../lib/api-config";
import type {
  ActuatorHealth,
  Dataset,
  DatasetKind,
  FrequencySlug,
  ImportForm,
  ImportResult,
  ObservationWindow,
  PageResponse,
  ReferenceInfo,
  Series,
  SeriesStatistics,
} from "./types";

const base = API_PREFIX.measurement;

/**
 * Sort keys accepted by `GET /api/series` (the service maps unknown properties
 * to createdAt; only these change the result meaningfully).
 */
export type SeriesSort =
  | "createdAt,desc"
  | "createdAt,asc"
  | "observationCount,desc"
  | "observationCount,asc"
  | null;
/** Non-null alias for option lists. */
export type SeriesSortValue = Exclude<SeriesSort, null>;

export const measurementApi = {
  listSeries: (
    params: {
      search?: string;
      kind?: DatasetKind | "";
      dataset?: string;
      onlyTargets?: boolean;
      page?: number;
      size?: number;
      sort?: SeriesSort;
    },
    signal?: AbortSignal,
  ) =>
    http.get<PageResponse<Series>>(`${base}/api/series`, {
      query: {
        search: params.search?.trim() || undefined,
        kind: params.kind || undefined,
        dataset: params.dataset?.trim() || undefined,
        onlyTargets: params.onlyTargets ? true : undefined,
        page: params.page ?? 0,
        size: params.size ?? 20,
        sort: params.sort ?? "createdAt,desc",
      },
      signal,
    }),

  datasets: (signal?: AbortSignal) => http.get<Dataset[]>(`${base}/api/datasets`, { signal }),

  series: (id: string, signal?: AbortSignal) => http.get<Series>(`${base}/api/series/${id}`, { signal }),

  statistics: (
    id: string,
    params: { from?: string; to?: string; latest?: number } = {},
    signal?: AbortSignal,
  ) =>
    http.get<SeriesStatistics>(`${base}/api/series/${id}/statistics`, {
      query: { from: params.from, to: params.to, latest: params.latest ?? 0 },
      signal,
    }),

  observations: (
    id: string,
    params: { from?: string; to?: string; page?: number; size?: number; sort?: "observedAt,asc" | "observedAt,desc" },
    signal?: AbortSignal,
  ) =>
    http.get<ObservationWindow>(`${base}/api/series/${id}/observations`, {
      query: {
        from: params.from,
        to: params.to,
        page: params.page ?? 0,
        size: params.size ?? 50,
        sort: params.sort ?? "observedAt,desc",
      },
      signal,
    }),

  /** The last `size` observations (oldest first) — used for the explorer chart. */
  window: (id: string, size: number, signal?: AbortSignal) =>
    http.get<ObservationWindow>(`${base}/api/series/${id}/window`, {
      query: { size, sort: "asc" },
      signal,
    }),

  importFile: (form: ImportForm, signal?: AbortSignal) => {
    // Text parts are sent as Blob parts so Spring binds them to @RequestPart
    // (plain FormData strings are only reliably bound to @RequestParam).
    const text = (value: string) => new Blob([value], { type: "text/plain" });
    const body = new FormData();
    body.append("file", form.file, form.file.name);
    body.append("datasetName", text(form.datasetName));
    body.append("datasetKind", text(form.datasetKind));
    body.append("targetVariable", text(form.targetVariable));
    body.append("unit", text(form.unit));
    body.append("frequency", text(form.frequency as FrequencySlug));
    if (form.source) body.append("source", text(form.source));
    if (form.startTime) body.append("startTime", text(form.startTime));
    if (form.endTime) body.append("endTime", text(form.endTime));
    body.append("allowDstGap", text(String(form.allowDstGap)));
    body.append("skipInvalidRows", text(String(form.skipInvalidRows)));
    return http.postForm<ImportResult>(`${base}/api/data/import`, body, { signal, timeoutMs: 600_000 });
  },

  /** Actuator endpoint: public (no Basic) but harmless to send the header. */
  actuatorHealth: (signal?: AbortSignal) => http.get<ActuatorHealth>(`${base}/actuator/health`, { signal }),
};

export interface ReferenceApi {
  reference: (dataset: string, signal?: AbortSignal) => Promise<ReferenceInfo>;
}
