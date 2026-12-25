/**
 * Where each backend lives. In development Vite proxies the prefixes
 * (vite.config.ts); in Docker nginx does (nginx/default.conf). UI code always
 * calls the relative prefix, never an absolute service URL.
 */
export const API_PREFIX = {
  measurement: "/measurement",
  forecast: "/forecast",
  alert: "/alert",
} as const;

export function buildQuery(params: Record<string, string | number | boolean | null | undefined>): string {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value === null || value === undefined || value === "") continue;
    search.set(key, String(value));
  }
  const query = search.toString();
  return query ? `?${query}` : "";
}

export const STALE = {
  /** Data that only changes when an import or a forecast happens. */
  catalog: 60_000,
  /** Paginated history lists. */
  list: 15_000,
  /** Live counters (alerts summary, system health). */
  live: 10_000,
} as const;
