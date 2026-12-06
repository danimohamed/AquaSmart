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

export interface ApiCredentials {
  username: string;
  password: string;
}

/**
 * Credentials from the build environment (never committed). `VITE_API_PASSWORD`
 * is empty by default: the Spring services reject an account with a blank
 * password, so an empty value simply yields a 401 that the UI explains.
 */
export function readCredentials(env: ImportMetaEnv = import.meta.env): ApiCredentials {
  return {
    username: env.VITE_API_USER || "viewer",
    password: env.VITE_API_PASSWORD || "",
  };
}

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
