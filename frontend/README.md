# AquaSmart dashboard (frontend)

Operate-mode web console for **AquaSmart — water resource forecasting**. It reads
measurements, forecasts and alerts from the three Spring services and the
ai-inference registry. Every number on screen comes from an API response: a
failed call is rendered as **unavailable** with the reason, never estimated.

- React 19 + React Router 7, TanStack Query 5, Recharts 3
- Vite 8, TypeScript 7 (strict, `noUnusedLocals`), Tailwind CSS 4 (CSS-first, `src/styles/index.css`)
- Vitest 5 + Testing Library + jsdom

## Pages

| Route | Purpose |
|---|---|
| `/` | **Overview** — KPI cards (series, stored observations, archived forecasts, active alerts), dependency strip, sparkline/area chart of a selectable series, latest forecasts (model, window, latency, forecast instant, unit), inference latency from the latest completed forecasts, latest alerts |
| `/series` | **Measurement series** — searchable, filterable (kind, dataset), paginated list; row click opens the explorer |
| `/series/:id` | **Observation explorer** — area chart (last 100 / last 500 / current page), statistics panel (min, max, mean, median, P05, P95, σ) from `/statistics`, paginated observation table |
| `/import` | **Import** — drag & drop or picker (CSV/JSON), multipart fields `datasetName`, `datasetKind`, `targetVariable`, `unit`, `frequency`, `source`, optional `startTime`/`endTime`, `allowDstGap`, `skipInvalidRows`; client-side validation with inline messages; per-line violations from 422/409 bodies; quick-start guides (no data embedded) |
| `/forecast` | **Forecasting workspace** — series → model (LSTM/TCN) → window (24/48/72) → input source (`SERIES`, `REFERENCE_SNAPSHOT`, `REFERENCE_LIVE` for USGS only); horizon fixed at **1 step**; shows the resolved model version, feature order and architecture, then the archived prediction with provenance and latency |
| `/predictions` | **Prediction history** — filters (series, model, status, dataset key, created date range), pagination, row → detail |
| `/predictions/:id` | **Actual vs predicted** — MAE/RMSE/MAPE computed by the forecast service (`n/a` when no measurement exists), predicted-vs-actual chart, residual chart, point table |
| `/models` | **Model registry** — deployable LSTM/TCN versions with feature order, scaler, window, version, trained date and test metrics (MAE, RMSE, R²); banner explains that Persistence/Random Forest are research-only |
| `/alerts` | **Alerts** — summary counters, history with status/severity/source filters, acknowledge (PATCH), notification drawer, rule list with enable/disable and a create/edit form |
| `/health` | **System health** — measurement (`/measurement/actuator/health`), forecast (`/forecast/api/health`, which reports ai-inference and measurement), alert (`/alert/actuator/health`), model count and reference coverage |

Physical meaning is explicit everywhere: `m³ water consumption`,
`ft³/s river discharge`, `°C meteorological proxy — not water`. Alerts are
labelled **measurement violation** (real threshold breach) or **forecast
warning** (predicted value), with distinct colour *and* text.

## Environment variables

Read at build time from `import.meta.env` (Vite only inlines `VITE_*`):

| Variable | Default | Purpose |
|---|---|---|
| `VITE_API_USER` | `viewer` | HTTP Basic username for the Spring services |
| `VITE_API_PASSWORD` | *(empty)* | HTTP Basic password — **never commit it**; supply it in the environment or a local `.env` |
| `MEASUREMENT_SERVICE_URL` | `http://localhost:8081` | dev-server proxy target |
| `FORECAST_SERVICE_URL` | `http://localhost:8082` | dev-server proxy target |
| `ALERT_SERVICE_URL` | `http://localhost:8083` | dev-server proxy target |

The Spring services require HTTP Basic on `/api/**` and reject a blank password,
so an empty `VITE_API_PASSWORD` results in a 401 that the UI explains (it never
silently hides the failure). Write operations (import, forecast, rule changes,
acknowledge) additionally need an account with the `OPERATOR` role.

## Development

```bash
npm install
npm run dev        # http://localhost:5173 (proxies /measurement, /forecast, /alert)
npm run test       # vitest run (jsdom, no network)
npm run build      # tsc -b && vite build -> dist/
npm run preview    # serve dist/
```

Create `.env.local` (git-ignored) for credentials:

```
VITE_API_USER=operator
VITE_API_PASSWORD=…
```

## Docker

```bash
docker build -t aquasmart/frontend -f frontend/Dockerfile .
docker run --rm -p 8080:80 aquasmart/frontend
```

`nginx/default.conf` serves the SPA with history fallback, gzip, immutable cache
headers for hashed assets, a `/healthz` probe, and proxies `/measurement/`,
`/forecast/`, `/alert/` to `measurement-service:8081`, `forecast-service:8082`
and `alert-service:8083` (prefix stripped, `Authorization` forwarded).

Build-time variable: `VITE_API_USER` (default `viewer`). Do **not** bake
`VITE_API_PASSWORD` into a shared image — it ends up in the JavaScript bundle;
let the gateway inject Basic credentials instead.

## Testing

`npm run test` covers: number/date/dataset-key formatting (units printed
verbatim, UTC labels), the API client (Basic auth, query building, multipart
without a manual content type, shared `ApiError` parsing, timeouts, network
failures), `DataBoundary` (skeleton / error + retry / empty / success),
import-form validation and rendering, forecast selection logic (dataset keys,
available models/windows, live-source restriction, resets with explanations) and
alert severity/source mapping plus rule-form validation. No test performs a real
network call.

## Notes and known backend contract gaps

- The import form sends the identifiers as multipart text fields.
  `MeasurementController.importFile` declares them with `@RequestParam`;
  Spring only binds multipart **text parts** to `@RequestParam` reliably with
  `@RequestPart` (or `MultipartFile`-style binding). If imports fail with
  `MISSING_PARAMETER`, change those parameters to `@RequestPart`.
- The alert summary is mapped at `GET /api/alerts/summary`; it is declared
  before `GET /api/alerts/{id}` so the literal path is not shadowed by the UUID
  variable.
- `GET /api/series` sorts by `createdAt` (there is no `observedAt` sort key on a
  series), so the "ending latest" option uses `endAt,desc`.
- Reference coverage on `/health` reads `GET /api/reference/{dataset}`, which the
  forecast service must proxy to ai-inference; when the proxy is absent the card
  shows "unavailable" rather than a guess.
- Forecast `historyUsed.{firstTimestamp,lastTimestamp,count}` are not populated
  by the forecast service today (the note string is), so the workspace shows the
  history *span* from `historyStartAt`/`historyEndAt` and the note verbatim.
