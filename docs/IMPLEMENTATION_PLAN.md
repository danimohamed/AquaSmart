# AquaSmart — Implementation Plan and Completion Report

**Baseline:** the existing research project (commit `9165331`, v1.1,
40 Python tests passing).
**Delivered:** four services + dashboard + Docker Compose, committed in
dedicated per-phase commits. Nothing in `config/`, `data/`, `results/`,
`notebooks/`, `scripts/` or `tests/` was modified.

---

## Phase 0 — Repository audit and architecture (commit `d130f43`)

What the repository actually contained (verified, not assumed):

| Area | Finding |
| --- | --- |
| Languages | Python 3.12/3.13 (PyTorch training), LaTeX, Markdown; no Java, no web layer |
| Data | KIT/Siemens consumption (`m³/h`, 2016-01-01 → 2021-04-01, 46,026 hourly rows after DST reconciliation), USGS Potomac discharge (`ft³/s`, 2010 → 2019, 3,652 daily rows), Jena climate (`°C`, 2009 → 2016, 70,129 hourly rows) |
| Models | 18 checkpoints `results/multidataset/<dataset>/checkpoints/{lstm,tcn}_seq{24,48,72}.pt` + Persistence/Random Forest research comparisons |
| Protocol | 70/15/15 chronological split, `StandardScaler` fit on train only, one-step horizon, feature order from `config/config.yaml` |
| Verification | the stored scaler + feature order reproduce the saved predictions (USGS LSTM and KIT TCN to <1e-3) |
| Docs | `docs/FINAL_AUDIT.md` (DST reconciliation, no fabricated results), `docs/PRESENTATION_PREPARATION.md`, scientific article PDF |

Decision recorded before coding: **do not retrain**, **do not re-implement
preprocessing in Java**, isolate inference in Python, share one PostgreSQL
instance with one schema per service.

Assumption (the user could not answer during the run): reference forecasts
default to the **researched snapshot**, with live USGS access available but
optional (`REFERENCE_LIVE`, cached, best effort).

## Phase 1 — Model artefact export and equivalence (commit `4470ca2`)

* `scripts/build_registry.py` converts each checkpoint to a numpy `.npz`
  (weights + the **training** scaler vectors + SHA-256 of both files) and writes
  `registry.json` with 18 entries. Torch is not used at runtime.
* `scripts/verify_equivalence.py`: **18/18** models within 1e-4 of the torch
  forward pass (max diff 1.4e-7) and within `0.01 × target std` of the stored
  research predictions.
* No training code, config or checkpoint was touched.

## Phase 2 — PostgreSQL schema and measurement-service (commit `d130f43`)

* Flyway `V1__measurement_schema.sql`: `datasets`, `measurement_series`,
  `observations` (unique `(series_id, observed_at)`), `import_jobs`.
* Strict import validation (columns, ISO timestamps, constant grid, units,
  missing values, DST policy, optional lenient mode that reports skipped lines
  and never interpolates).
* Endpoints: `POST /api/data/import`, `POST /api/data/import/json`,
  `GET /api/datasets`, `/api/series`, `/api/series/{id}`,
  `/api/series/{id}/observations`, `/api/series/{id}/window`,
  `/api/series/{id}/statistics`, `/api/series/{id}/range`,
  `GET /api/observations/{id}`.
* Dataset kinds (`WATER_CONSUMPTION`, `RIVER_DISCHARGE`,
  `METEOROLOGICAL_PROXY`) are enforced model-side, API-side and UI-side.

## Phase 3 — ai-inference (commit `4470ca2`)

FastAPI service: `/health`, `/models`, `/models/{id}`, `/datasets`,
`/reference/{dataset}`, `POST /predict` (explicit window or reference window).
Validation of shape, feature order, grid and NaN; stable error codes; no training
path. 76 tests.

## Phase 4 — forecast-service (commit `4470ca2`)

Model registry mirror, compatibility guards (dataset key, target, unit, feature
order, window), window construction from measurement-service, inference call,
archival of the prediction with model/version/horizon/latency/provenance,
history listing, comparison with measured values, alert hand-over.

## Phase 5 — alert-service (commit `4470ca2`)

Rules (upper/lower × warning/critical, measurement vs forecast, sustained
points, notification preferences), evaluation engine, deduplication key with a
database unique constraint, lifecycle (active → acknowledged → resolved),
notifications (console/webhook/e-mail stub), re-evaluation on forecast and on a
schedule. 22 tests.

## Phase 6 — Frontend (commit `860affa`)

React 19 + TypeScript + Vite + Tailwind + TanStack Query + Recharts, nginx
gateway, 10 pages, real loading/empty/error states, explicit physical-meaning
badges, 64 tests.

## Phase 7 — Docker Compose (commit `860affa`)

`infrastructure/docker-compose.yml` (postgres, ai-inference, three services, frontend;
health checks, dependency ordering, named volumes, restart policies),
`infrastructure/.env.example`, multi-stage Dockerfiles.

## Phase 8 — End-to-end verification and documentation (commits `860affa`, `6aa53d5`)

The application was **run against a real PostgreSQL 18 instance with the real
datasets**, which surfaced and fixed five real defects:

| # | Defect | Effect | Fix |
| --- | --- | --- | --- |
| 1 | Window rows repeated the target value in every feature | predictions like −80,979 m³/h | per-variable feature lookup (`findFeatureValues`) + regression test |
| 2 | `/window` without `before` returned the **oldest** rows | forecasts from 2016 instead of the series end | latest-observation query |
| 3 | ai-inference DTOs did not map its snake_case JSON | no prediction could complete (`sequenceLength` 0, null timestamps, "0 servable models") | explicit `@JsonProperty` on the three DTOs + contract tests |
| 4 | Registry mirror skipped existing rows | stale rows never repaired | `ModelVersion.refreshFrom` on sync |
| 5 | Vite proxied the bare `/forecast`, `/alert`, `/series` prefixes | deep links (and reloads) returned backend JSON | proxy only `/…/api` and `/…/actuator` |
| 6 | `beforeTimestamp` ignored for `SERIES` | no historical backtest, `/comparison` always empty | window now ends before the requested instant |

Verified end-to-end (real data, real services):

```
import  KIT  46,026 rows / USGS 3,652 / Jena 70,129  → PostgreSQL (685,963 observations)
forecast TCN-48 KIT "SERIES"        → 1,573.64 m³/h, 2.39 ms inference
forecast LSTM-48 KIT "SERIES"       → 1,550.76 m³/h, 6.44 ms inference
backtest TCN-48 (before 2021-03-01) → 1,357.37 m³/h vs actual 1,376.00 → MAE 18.63, MAPE 1.35 %
alert   forecast rule 1,500/2,000   → WARNING, occurrences 2 → deduplicated, then ACKNOWLEDGED
alert   measurement rule 2,000      → WARNING "Measured value 2096.0 m³/h"
health  all dependencies UP, 18 models mirrored
```

Artefact fidelity check: feeding the last 48 KIT rows to the `.npz` artefact
reproduces the stored research prediction for the same window to 1e-4 (`1573.6429809166007`).

### Test results at the end of the phase

| Suite | Result |
| --- | --- |
| `backend` (Java, H2) | **74 tests**, 0 failures (measurement 33, forecast 19, alert 22) |
| `ai-inference` (pytest) | **76 tests**, 18/18 equivalence |
| `frontend` (vitest) | **64 tests**, `tsc -b` clean, production build green |
| research pipeline (`python -m pytest tests`) | **40 tests** green (unchanged) |

---

## What remains (and why it is out of scope)

| Item | Status |
| --- | --- |
| Docker Compose **build/run verification on this machine** | **not proven here.** The Docker Desktop VM disk went read-only (`overlayfs … read-only file system`) because the host C: drive dropped to 5.2 GB free with a 49 GB Docker disk image. 1.4 GB was reclaimed and the daemon restarted once, the build reached the final `COPY` of each service and then failed on the same read-only overlay, and Docker Desktop now exits at start-up without bringing the engine pipe back. `docker compose config` validates, the frontend image was built successfully once (all three earlier frontend Dockerfile defects were fixed that way), and the identical topology was verified as local processes against real PostgreSQL (see Phase 8). Re-run §1 of `DEPLOYMENT_GUIDE.md` after freeing disk space or after Docker Desktop's own repair/reset. |
| Multi-step / recursive forecasting | deliberately not implemented (needs its own validation protocol) |
| Deploying Persistence / Random Forest | deliberately not integrated (research comparisons) |
| Testcontainers-based PostgreSQL integration tests | not added; the services were verified against a real PostgreSQL instance manually (documented above) |
| TLS, OAuth2/OIDC, RBAC per endpoint | demo-grade HTTP Basic only |
| Message broker for forecast → alert | REST call plus a scheduled sweep |
| Live USGS verification in the demo path | implemented and cached; NWIS can take ~30 s, so the demo uses the snapshot |
