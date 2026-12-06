import { http } from "./client";
import { API_PREFIX } from "../lib/api-config";
import type {
  ActuatorHealth,
  Alert,
  AlertRule,
  AlertRuleRequest,
  AlertStatusSlug,
  AlertSummary,
  EventSourceSlug,
  NotificationRecord,
  PageResponse,
  SeveritySlug,
} from "./types";

const base = API_PREFIX.alert;

export interface AlertListParams {
  seriesId?: string;
  status?: AlertStatusSlug | "";
  severity?: SeveritySlug | "";
  source?: EventSourceSlug | "";
  from?: string;
  to?: string;
  page?: number;
  size?: number;
  sort?: "eventAt,desc" | "eventAt,asc" | "severity,desc";
}

export const alertApi = {
  summary: (signal?: AbortSignal) => http.get<AlertSummary>(`${base}/api/alerts/summary`, { signal }),

  listAlerts: (params: AlertListParams, signal?: AbortSignal) =>
    http.get<PageResponse<Alert>>(`${base}/api/alerts`, {
      query: {
        seriesId: params.seriesId,
        status: params.status || undefined,
        severity: params.severity || undefined,
        source: params.source || undefined,
        from: params.from,
        to: params.to,
        page: params.page ?? 0,
        size: params.size ?? 20,
        sort: params.sort ?? "eventAt,desc",
      },
      signal,
    }),

  alert: (id: string, signal?: AbortSignal) => http.get<Alert>(`${base}/api/alerts/${id}`, { signal }),

  acknowledge: (id: string, signal?: AbortSignal) =>
    http.patch<Alert>(`${base}/api/alerts/${id}/acknowledge`, undefined, { signal }),

  notifications: (id: string, signal?: AbortSignal) =>
    http.get<NotificationRecord[]>(`${base}/api/alerts/${id}/notifications`, { signal }),

  listRules: (datasetKind?: string, signal?: AbortSignal) =>
    http.get<AlertRule[]>(`${base}/api/alerts/rules`, { query: { datasetKind }, signal }),

  createRule: (body: AlertRuleRequest, signal?: AbortSignal) =>
    http.post<AlertRule>(`${base}/api/alerts/rules`, body, { signal }),

  updateRule: (id: string, body: AlertRuleRequest, signal?: AbortSignal) =>
    http.put<AlertRule>(`${base}/api/alerts/rules/${id}`, body, { signal }),

  setRuleEnabled: (id: string, enabled: boolean, signal?: AbortSignal) =>
    http.patch<AlertRule>(`${base}/api/alerts/rules/${id}/enabled`, { enabled }, { signal }),

  actuatorHealth: (signal?: AbortSignal) => http.get<ActuatorHealth>(`${base}/actuator/health`, { signal }),

  /**
   * ai-inference reference metadata. It is exposed by forecast-service
   * (`GET /api/reference/{dataset}`), not by alert-service, so it lives in
   * forecast.ts — kept out of this module to avoid silently hitting the wrong
   * service through the gateway prefix.
   */
};
