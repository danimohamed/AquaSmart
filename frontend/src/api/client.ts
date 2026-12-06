import type { ApiErrorBody } from "./types";
import { readCredentials } from "../lib/api-config";

/**
 * HTTP client for the three Spring services.
 *
 * - HTTP Basic credentials come from `import.meta.env` (see `readCredentials`);
 * - every request is abortable (`AbortController`) and bounded by a timeout;
 * - every failure becomes an {@link ApiClientError} that understands the shared
 *   `ApiError` body (`{code, message, path, details, violations}`).
 */

export type ApiErrorKind = "http" | "network" | "timeout" | "aborted" | "parse";

export class ApiClientError extends Error {
  readonly kind: ApiErrorKind;
  readonly status: number | null;
  readonly code: string | null;
  readonly details: Record<string, unknown> | null;
  readonly violations: { field?: string; message?: string }[];
  readonly body: ApiErrorBody | null;
  readonly url: string;

  constructor(init: {
    message: string;
    kind: ApiErrorKind;
    url: string;
    status?: number | null;
    code?: string | null;
    details?: Record<string, unknown> | null;
    violations?: { field?: string; message?: string }[];
    body?: ApiErrorBody | null;
  }) {
    super(init.message);
    this.name = "ApiClientError";
    this.kind = init.kind;
    this.status = init.status ?? null;
    this.code = init.code ?? null;
    this.details = init.details ?? null;
    this.violations = init.violations ?? [];
    this.body = init.body ?? null;
    this.url = init.url;
  }

  /** Actionable, operator-facing explanation (used by the error state UI). */
  get friendlyMessage(): string {
    if (this.kind === "timeout") return "The service did not answer in time. It may be starting up; retry in a moment.";
    if (this.kind === "network") return "The service is unreachable. Check that it is running and that the gateway proxy is configured.";
    if (this.status === 401) return "Authentication failed (401). Set VITE_API_USER / VITE_API_PASSWORD to an account with a password.";
    if (this.status === 403) return "This account is not allowed to perform that operation (OPERATOR role required).";
    if (this.status === 404) return this.message || "The requested resource does not exist.";
    if (this.kind === "parse") return "The service returned a response the dashboard could not read.";
    return this.message;
  }

  /** Per-field messages for inline form errors (`VALIDATION_ERROR` bodies). */
  fieldErrors(): Record<string, string> {
    const out: Record<string, string> = {};
    for (const violation of this.violations) {
      if (violation.field) out[violation.field] = violation.message ?? "Invalid value";
    }
    const details = this.details ?? {};
    if (Array.isArray(details.violations)) {
      for (const raw of details.violations as unknown[]) {
        if (raw && typeof raw === "object") {
          const item = raw as { line?: number; field?: string; message?: string };
          if (item.field) out[`line:${item.line ?? "?"}`] = item.message ?? "Invalid value";
        }
      }
    }
    return out;
  }
}

let credentialsOverride: { username: string; password: string } | null = null;

/** Tests and tools may inject credentials; the app never calls this. */
export function setAuthCredentials(credentials: { username: string; password: string } | null): void {
  credentialsOverride = credentials;
}

export function authorizationHeader(): string {
  const credentials = credentialsOverride ?? readCredentials();
  // btoa handles Latin-1 only; UTF-8 encode first so non-ASCII passwords work.
  const bytes = new TextEncoder().encode(`${credentials.username}:${credentials.password}`);
  let binary = "";
  bytes.forEach((byte) => {
    binary += String.fromCharCode(byte);
  });
  return `Basic ${btoa(binary)}`;
}

/**
 * Parse an error response body into the shared shape. Exported for tests and
 * for callers that receive an error body out of band (e.g. a logged payload).
 */
export function parseApiErrorBody(status: number, text: string, url: string, statusText = ""): ApiClientError {
  let body: ApiErrorBody | null = null;
  try {
    if (text.trim()) body = JSON.parse(text) as ApiErrorBody;
  } catch {
    body = null;
  }
  if (body && typeof body === "object") {
    return new ApiClientError({
      kind: "http",
      url,
      status: body.status ?? status,
      code: body.code ?? null,
      message: body.message || statusText || `HTTP ${status}`,
      details: body.details ?? null,
      violations: Array.isArray(body.violations) ? body.violations : [],
      body,
    });
  }
  return new ApiClientError({
    kind: "http",
    url,
    status,
    code: null,
    message: text.trim() ? text.trim().slice(0, 300) : statusText || `HTTP ${status}`,
  });
}

export interface RequestOptions {
  method?: "GET" | "POST" | "PUT" | "PATCH" | "DELETE";
  query?: Record<string, string | number | boolean | null | undefined>;
  body?: unknown;
  form?: FormData;
  signal?: AbortSignal;
  timeoutMs?: number;
  headers?: Record<string, string>;
}

export const DEFAULT_TIMEOUT_MS = 20_000;

function withQuery(path: string, query: RequestOptions["query"]): string {
  if (!query) return path;
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(query)) {
    if (value === null || value === undefined || value === "") continue;
    search.set(key, String(value));
  }
  const suffix = search.toString();
  return suffix ? `${path}${path.includes("?") ? "&" : "?"}${suffix}` : path;
}

async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const { method = "GET", body, form, timeoutMs = DEFAULT_TIMEOUT_MS, headers = {} } = options;
  const url = withQuery(path, options.query);

  const controller = new AbortController();
  let timedOut = false;
  const timer = setTimeout(() => {
    timedOut = true;
    controller.abort();
  }, timeoutMs);
  const onExternalAbort = () => controller.abort();
  options.signal?.addEventListener("abort", onExternalAbort);

  const init: RequestInit = {
    method,
    signal: controller.signal,
    headers: { Accept: "application/json", Authorization: authorizationHeader(), ...headers },
  };
  if (form) {
    // Never set Content-Type manually: the browser adds the multipart boundary.
    init.body = form;
  } else if (body !== undefined) {
    (init.headers as Record<string, string>)["Content-Type"] = "application/json";
    init.body = JSON.stringify(body);
  }

  try {
    let response: Response;
    try {
      response = await fetch(url, init);
    } catch (error) {
      if (timedOut) throw new ApiClientError({ kind: "timeout", url, message: `Timed out after ${timeoutMs} ms`, code: "TIMEOUT" });
      if (options.signal?.aborted || (error as Error)?.name === "AbortError") {
        throw new ApiClientError({ kind: "aborted", url, message: "Request cancelled", code: "ABORTED" });
      }
      throw new ApiClientError({ kind: "network", url, message: (error as Error)?.message ?? "Network error", code: "NETWORK" });
    }

    const text = await response.text();
    if (!response.ok) {
      throw parseApiErrorBody(response.status, text, url, response.statusText);
    }
    if (response.status === 204 || text.trim() === "") return undefined as T;
    try {
      return JSON.parse(text) as T;
    } catch {
      throw new ApiClientError({ kind: "parse", url, status: response.status, message: "Invalid JSON in response" });
    }
  } finally {
    clearTimeout(timer);
    options.signal?.removeEventListener("abort", onExternalAbort);
  }
}

export const http = {
  get: <T>(path: string, options: Omit<RequestOptions, "method" | "body"> = {}) => request<T>(path, { ...options, method: "GET" }),
  post: <T>(path: string, body: unknown, options: Omit<RequestOptions, "method" | "body"> = {}) =>
    request<T>(path, { ...options, method: "POST", body }),
  postForm: <T>(path: string, form: FormData, options: Omit<RequestOptions, "method" | "form"> = {}) =>
    request<T>(path, { ...options, method: "POST", form }),
  put: <T>(path: string, body: unknown, options: Omit<RequestOptions, "method" | "body"> = {}) =>
    request<T>(path, { ...options, method: "PUT", body }),
  patch: <T>(path: string, body: unknown, options: Omit<RequestOptions, "method" | "body"> = {}) =>
    request<T>(path, { ...options, method: "PATCH", body }),
};
