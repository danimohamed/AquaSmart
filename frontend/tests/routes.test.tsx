import { render } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { beforeEach, describe, expect, it, vi } from "vitest";

/**
 * Smoke test: every route renders without crashing against a mocked API and
 * exposes exactly one <h1> plus the primary landmark structure.
 */

const series = {
  id: "11111111-1111-1111-1111-111111111111",
  datasetId: "d1",
  datasetName: "USGS NWIS — Potomac River at Little Falls (01646500)",
  datasetDescription: null,
  datasetSource: null,
  datasetKind: "RIVER_DISCHARGE",
  datasetKindLabel: "Hydrological observation (river discharge)",
  proxy: false,
  waterConsumption: false,
  variable: "Discharge (ft3/s)",
  unit: "ft³/s",
  frequency: "P1D",
  target: true,
  observationCount: 3,
  startAt: "2019-12-29T00:00:00Z",
  endAt: "2019-12-31T00:00:00Z",
  valueMin: 6000,
  valueMax: 7000,
  valueMean: 6600,
  valueStddev: 400,
  skippedRows: 0,
  createdAt: null,
  updatedAt: null,
};

const page = (content: unknown[]) => ({ content, page: 0, size: 20, totalElements: content.length, totalPages: 1, first: true, last: true });

const { measurementApi, forecastApi, alertApi } = vi.hoisted(() => {
  const measurementApi = {
  listSeries: vi.fn(async () => page([series])),
  datasets: vi.fn(async () => []),
  series: vi.fn(async () => series),
  statistics: vi.fn(async () => ({ seriesId: series.id, variable: series.variable, unit: series.unit, from: null, to: null, count: 3, firstObservation: null, lastObservation: null, min: 6000, max: 7000, mean: 6600, stddev: 400, median: 6600, p05: 6100, p95: 6900, latest: [] })),
  observations: vi.fn(async () => ({ ...page([]), frequency: "P1D", unit: "ft³/s", referenceTimestamp: null, featureOrder: [], content: [] })),
  window: vi.fn(async () => ({ ...page([{ id: 1, timestamp: "2019-12-31T00:00:00Z", value: 6000, features: {} }]), frequency: "P1D", unit: "ft³/s", referenceTimestamp: null, featureOrder: [], content: [{ id: 1, timestamp: "2019-12-31T00:00:00Z", value: 6000, features: {} }] })),
  importFile: vi.fn(),
  actuatorHealth: vi.fn(async () => ({ status: "UP" })),
};

  const forecastApi = {
  listPredictions: vi.fn(async () => page([])),
  prediction: vi.fn(),
  comparison: vi.fn(),
  createPrediction: vi.fn(),
  models: vi.fn(async () => []),
  model: vi.fn(),
  health: vi.fn(async () => ({ service: "forecast-service", timestamp: new Date().toISOString(), modelsRegistered: 0, aiInference: { status: "ok", modelsAvailable: 18 }, measurement: { status: "ok", seriesCount: 1 }, predictions: { total: 0, completed: 0, failed: 0 } })),
  actuatorHealth: vi.fn(async () => ({ status: "UP" })),
};

  const alertApi = {
  summary: vi.fn(async () => ({ active: 0, acknowledged: 0, resolved: 0, criticalActive: 0, warningActive: 0, latest: [], lastAlertAt: null })),
  listAlerts: vi.fn(async () => page([])),
  alert: vi.fn(),
  acknowledge: vi.fn(),
  notifications: vi.fn(async () => []),
  listRules: vi.fn(async () => []),
  createRule: vi.fn(),
  updateRule: vi.fn(),
  setRuleEnabled: vi.fn(),
  actuatorHealth: vi.fn(async () => ({ status: "UP" })),
  reference: vi.fn(async (dataset: string) => ({ dataset, dataset_name: dataset, kind: "", is_proxy: false, is_water_consumption: false, target: "", target_unit: "", frequency: "1D", step_minutes: 1440, feature_order: [], units: {}, available: false, rows: null, start: null, end: null, live_source: { available: false }, timestamp: new Date().toISOString() })),
};

  return { measurementApi, forecastApi, alertApi };
});

vi.mock("../src/api/measurement", () => ({ measurementApi }));
vi.mock("../src/api/forecast", () => ({ forecastApi, buildPredictionRequest: (input: unknown) => input }));
vi.mock("../src/api/alert", () => ({ alertApi }));

import { App } from "../src/App";
import { ThemeProvider } from "../src/theme/ThemeProvider";
import { createTestQueryClient } from "./helpers";
import { QueryClientProvider } from "@tanstack/react-query";

beforeEach(() => {
  vi.clearAllMocks();
});

async function renderRoute(path: string) {
  const client = createTestQueryClient();
  const result = render(
    <ThemeProvider>
      <QueryClientProvider client={client}>
        <MemoryRouter initialEntries={[path]}>
          <App />
        </MemoryRouter>
      </QueryClientProvider>
    </ThemeProvider>,
  );
  // Resolve the lazily imported route chunk and its initial queries. The
  // timeout is generous because the chunk is transformed on first use while
  // other test files run in parallel.
  // Resolve the lazily imported route chunk and its initial queries.
  await result.findByRole("heading", { level: 1 }, { timeout: 15_000 });
  return result;
}

describe("routes", () => {
  it.each([
    ["/", /operational overview/i],
    ["/series", /measurement series/i],
    ["/import", /import measurements/i],
    ["/forecast", /forecasting workspace/i],
    ["/predictions", /prediction history/i],
    ["/models", /model registry/i],
    ["/alerts", /^alerts$/i],
    ["/health", /system health/i],
    ["/nope", /page not found/i],
  ])("renders %s", async (path, heading) => {
    const { container, findByRole } = await renderRoute(path);
    expect(container.querySelectorAll("h1")).toHaveLength(1);
    const h1 = container.querySelector("h1");
    expect(h1?.textContent ?? "").toMatch(heading);
    expect(await findByRole("navigation", { name: "Sections" })).toBeInTheDocument();
  });

  it("renders the series explorer", async () => {
    const { container, findByText } = await renderRoute(`/series/${series.id}`);
    // The heading is data-driven: it switches from the loading placeholder to
    // the series identity once /api/series/{id} resolves.
    await vi.waitFor(
      () => expect(container.querySelector("h1")?.textContent ?? "").toMatch(/Discharge/),
      { timeout: 5_000 },
    );
    expect(await findByText(/Observations/)).toBeInTheDocument();
  });
});
