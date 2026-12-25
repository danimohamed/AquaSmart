import { saveSession } from "../src/session";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ApiClientError, authorizationHeader, http, parseApiErrorBody } from "../src/api/client";

function mockFetch(status: number, body: string, init: { statusText?: string; json?: boolean } = {}) {
  const response = {
    ok: status >= 200 && status < 300,
    status,
    statusText: init.statusText ?? "",
    text: async () => body,
  } as unknown as Response;
  const spy = vi.fn().mockResolvedValue(response);
  vi.stubGlobal("fetch", spy);
  return spy;
}

describe("authorizationHeader", () => {
  beforeEach(() => saveSession(null));
  afterEach(() => saveSession(null));

  it("encodes credentials as a bearer token", () => {
    saveSession({username:"viewer", roles:[], token:"example", expiresAt:Date.now()+60000});
    expect(authorizationHeader()).toBe("Bearer example");
  });
});

describe("parseApiErrorBody", () => {
  it("parses the shared ApiError contract", () => {
    const body = JSON.stringify({
      timestamp: "2026-12-03T20:00:00Z",
      status: 422,
      error: "Unprocessable Entity",
      code: "INVALID_IMPORT",
      message: "2 violations found in the uploaded file",
      path: "/api/data/import",
      details: { violations: [] },
    });
    const error = parseApiErrorBody(422, body, "/measurement/api/data/import");
    expect(error).toBeInstanceOf(ApiClientError);
    expect(error.status).toBe(422);
    expect(error.code).toBe("INVALID_IMPORT");
    expect(error.message).toMatch(/2 violations/);
    expect(error.details).toEqual({ violations: [] });
  });

  it("exposes field violations for inline form errors", () => {
    const body = JSON.stringify({
      status: 400,
      code: "VALIDATION_ERROR",
      message: "Request validation failed",
      violations: [
        { field: "datasetName", message: "must not be blank" },
        { field: "upperWarning", message: "must be < upperCritical" },
      ],
    });
    const error = parseApiErrorBody(400, body, "/alert/api/alerts/rules");
    expect(error.fieldErrors()).toEqual({
      datasetName: "must not be blank",
      upperWarning: "must be < upperCritical",
    });
  });

  it("falls back to the raw text for non-JSON error bodies", () => {
    const error = parseApiErrorBody(502, "Bad gateway", "/forecast/api/health");
    expect(error.code).toBeNull();
    expect(error.message).toBe("Bad gateway");
  });

  it("explains authentication failures", () => {
    const error = parseApiErrorBody(401, JSON.stringify({ status: 401, code: "UNAUTHORIZED", message: "Bad credentials" }), "/u");
    expect(error.friendlyMessage).toMatch(/Sign in/);
  });
});

describe("http client", () => {
  beforeEach(() => saveSession({username:"viewer", roles:[], token:"example", expiresAt:Date.now()+60000}));
  afterEach(() => {
    vi.unstubAllGlobals();
    saveSession(null);
  });

  it("sends JSON, query parameters and bearer auth", async () => {
    const spy = mockFetch(200, JSON.stringify({ content: [], page: 0 }));
    const result = await http.get<{ page: number }>("/measurement/api/series", {
      query: { search: "potomac", page: 0, size: 20, empty: "" },
    });
    expect(result.page).toBe(0);
    const [url, init] = spy.mock.calls[0] as [string, RequestInit];
    expect(url).toBe("/measurement/api/series?search=potomac&page=0&size=20");
    const headers = init.headers as Record<string, string>;
    expect(headers.Authorization).toBe("Bearer example");
    expect(init.method).toBe("GET");
  });

  it("posts a JSON body with the right content type", async () => {
    const spy = mockFetch(201, JSON.stringify({ id: "x" }));
    await http.post("/forecast/api/predictions", { seriesId: "s", model: "TCN" });
    const [, init] = spy.mock.calls[0] as [string, RequestInit];
    const headers = init.headers as Record<string, string>;
    expect(headers["Content-Type"]).toBe("application/json");
    expect(init.body).toBe(JSON.stringify({ seriesId: "s", model: "TCN" }));
  });

  it("does not set a content type for multipart forms (boundary is generated)", async () => {
    const spy = mockFetch(201, JSON.stringify({ insertedRows: 1 }));
    const form = new FormData();
    form.append("datasetName", "KIT");
    await http.postForm("/measurement/api/data/import", form);
    const [, init] = spy.mock.calls[0] as [string, RequestInit];
    const headers = init.headers as Record<string, string>;
    expect(headers["Content-Type"]).toBeUndefined();
    expect(init.body).toBe(form);
  });

  it("throws a typed error for HTTP failures", async () => {
    mockFetch(404, JSON.stringify({ status: 404, code: "NOT_FOUND", message: "Series does not exist" }));
    await expect(http.get("/measurement/api/series/abc")).rejects.toMatchObject({
      kind: "http",
      status: 404,
      code: "NOT_FOUND",
      message: "Series does not exist",
    });
  });

  it("maps a network failure to kind=network", async () => {
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new TypeError("Failed to fetch")));
    await expect(http.get("/alert/api/alerts")).rejects.toMatchObject({ kind: "network", code: "NETWORK" });
  });

  it("aborts after the timeout", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(
        (_url: string, init: RequestInit) =>
          new Promise((_resolve, reject) => {
            init.signal?.addEventListener("abort", () => reject(Object.assign(new Error("aborted"), { name: "AbortError" })));
          }),
      ),
    );
    await expect(http.get("/forecast/api/health", { timeoutMs: 5 })).rejects.toMatchObject({ kind: "timeout", code: "TIMEOUT" });
  });
});
