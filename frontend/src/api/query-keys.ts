/**
 * Central query-key registry (TanStack Query). Keeping keys in one place makes
 * invalidation predictable: a rule edit invalidates `alerts` *and* `summary`.
 */
export const queryKeys = {
  series: {
    all: ["series"] as const,
    list: (params: Record<string, unknown>) => ["series", "list", params] as const,
    detail: (id: string) => ["series", "detail", id] as const,
    statistics: (id: string, params: Record<string, unknown>) => ["series", "statistics", id, params] as const,
    observations: (id: string, params: Record<string, unknown>) => ["series", "observations", id, params] as const,
    window: (id: string, size: number) => ["series", "window", id, size] as const,
    datasets: ["series", "datasets"] as const,
  },
  predictions: {
    all: ["predictions"] as const,
    list: (params: Record<string, unknown>) => ["predictions", "list", params] as const,
    detail: (id: string) => ["predictions", "detail", id] as const,
    comparison: (id: string) => ["predictions", "comparison", id] as const,
    bySeries: (seriesId: string) => ["predictions", "series", seriesId] as const,
  },
  models: {
    all: ["models"] as const,
    detail: (id: string) => ["models", "detail", id] as const,
  },
  alerts: {
    all: ["alerts"] as const,
    summary: ["alerts", "summary"] as const,
    list: (params: Record<string, unknown>) => ["alerts", "list", params] as const,
    detail: (id: string) => ["alerts", "detail", id] as const,
    notifications: (id: string) => ["alerts", "notifications", id] as const,
    rules: (datasetKind?: string) => ["alerts", "rules", datasetKind ?? "all"] as const,
  },
  health: {
    all: ["health"] as const,
    measurement: ["health", "measurement"] as const,
    forecast: ["health", "forecast"] as const,
    alert: ["health", "alert"] as const,
  },
  reference: {
    all: ["reference"] as const,
    dataset: (dataset: string) => ["reference", dataset] as const,
  },
} as const;
