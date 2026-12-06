# AquaSmart — Application Architecture

**Version:** 2.0.0 (microservices layer on top of the research project v1.1)
**Audience:** reviewing jury, maintainers, future developers.

This document describes the *application* built around the existing AquaSmart
research project. It does not restate the research results; those remain in
`results/`, `docs/FINAL_AUDIT.md` and the scientific article.

---

## 1. What already existed (and is preserved)

| Area | Artifact | Status after this phase |
| --- | --- | --- |
| Datasets | `data/raw/…` (KIT/Zenodo, USGS NWIS, Jena), `data/processed/*.parquet` | untouched |
| Scaler + features | `config/config.yaml`, training-time `StandardScaler` fit on the train split only | re-used verbatim by inference |
| Models | `results/**/checkpoints/*.pt` (18 checkpoints, LSTM + TCN + Persistence + Random Forest) | untouched (no retraining) |
| Metrics / predictions | `results/**/metrics.json`, `predictions.parquet` | untouched, surfaced read-only in the model registry |
| Notebooks | `notebooks/**` (dataset comparison) | untouched |
| Python tests | `tests/**` (40 tests) | still pass |
| Report | `docs/scientific-article/main.pdf`, `docs/FINAL_AUDIT.md` | untouched |

Nothing was deleted, retrained or re-labelled. The research pipeline keeps
running exactly as before; the services consume its **outputs**.

---

## 2. Target architecture (implemented)

```
                        ┌─────────────────────────────────────────────┐
   browser              │  frontend (React 19 + Vite + nginx gateway) │
                        │  10 pages, charts, forms, health view        │
                        └───────────────┬─────────────────────────────┘
                   /measurement/*  /forecast/*  /alert/*   (same origin)
        ┌───────────────┬─────────────┴────────────┬──────────────────┐
        ▼               ▼                          ▼                  ▼
┌───────────────┐ ┌──────────────┐          ┌──────────────┐   (proxied)
│ measurement-  │ │ forecast-    │─────────▶│ alert-       │
│ service       │ │ service      │  alerts  │ service      │
│ Spring Boot 3 │ │ Spring Boot 3│◀─────────│ Spring Boot 3│
│ :8081         │ │ :8082        │  reading │ :8083        │
└──────┬────────┘ └───┬──────┬───┘          └──────┬───────┘
       │              │      │                     │
       │  REST        │      │ REST (JSON)         │ REST
       │              │      ▼                     │
       │              │  ┌─────────────────────┐   │
       │              └─▶│ ai-inference        │◀──┘
       │                 │ FastAPI :8000       │
       │                 │ numpy forward pass  │
       │                 └─────────────────────┘
       ▼
┌──────────────────────────────────────────────┐
│ PostgreSQL 16 (one database, three schemas)  │
│  measurement.*   forecast.*   alert.*         │
└──────────────────────────────────────────────┘
```

| Service | Tech | Owns | Never touches |
| --- | --- | --- | --- |
| `measurement-service` | Java 21, Spring Boot 3.5, JPA, Flyway | `measurement` schema | `forecast.*`, `alert.*` |
| `forecast-service` | Java 21, Spring Boot 3.5, JPA, Flyway | `forecast` schema | `measurement.*`, `alert.*` |
| `alert-service` | Java 21, Spring Boot 3.5, JPA, Flyway | `alert` schema | `measurement.*`, `forecast.*` |
| `ai-inference` | Python 3.12, FastAPI, numpy | read-only artifacts + live cache | no database |
| `frontend` | React 19, TypeScript, Vite 8, Tailwind 4, recharts 3 | static bundle + nginx proxy | nothing directly |

### Why this split

* **Database per service, shared instance.** The MVP shares one PostgreSQL
  instance (cheap, one volume, one backup) but every service owns a **schema**
  and runs its own Flyway migrations. No service issues SQL against another
  schema: cross-service reads go through REST. Moving a service to its own
  instance later only changes `SPRING_DATASOURCE_URL`.
* **Model inference isolated in Python.** The trained checkpoints are PyTorch
  artifacts with a training-time scaler. Re-implementing them in Java would
  duplicate the preprocessing and risk silent drift; a Python service that
  loads the *same* registry preserves numerical equivalence (verified: 18/18
  entries within 1e-4, see `docs/MODEL_INTEGRATION.md`).
* **Frontend never sees internal addresses.** The browser calls
  `/measurement`, `/forecast`, `/alert` on its own origin; Vite (dev) and
  nginx (Docker) rewrite the prefix. No CORS wildcard is needed in Docker,
  and CORS is still configured per service for the Vite dev server.

---

## 3. Measurement series: three different physical quantities

The single most important domain rule. A measurement series always carries a
`dataset_kind`, and the services refuse to mix them:

| Dataset | `dataset_kind` | Physical meaning | Unit | Frequency | Period |
| --- | --- | --- | --- | --- | --- |
| **KIT / Siemens** | `WATER_CONSUMPTION` | actual water consumption of a mixed district (district metering area) | `m³/h` | hourly | 2016-01-01 → 2021-04-01 23:00 |
| **USGS Potomac** (`01646500`) | `RIVER_DISCHARGE` | river discharge (flow rate) at Little Falls | `ft³/s` | daily | 2010-01-01 → 2019-12-31 |
| **Jena Climate** | `METEOROLOGICAL_PROXY` | **proxy, non-hydrological**: weather station readings used as exogenous drivers | `°C`, `mm/h`, `h/h`, … | 10 min (resampled hourly for the comparisons) | 2009-01-01 → 2016-12-31 |

* Jena is flagged `is_proxy=true` everywhere it appears (registry entry, series
  metadata, API response, dashboard badge, alert rule).
* A model version declares the dataset key it was trained on
  (`instructor`, `usgs`, `jena`). `forecast-service` derives the key from the
  series' dataset name and refuses any mismatch with `INCOMPATIBLE_MODEL`
  **before** calling inference.
* Unit and target-variable checks (`UNIT_MISMATCH`, `TARGET_MISMATCH`,
  `FEATURE_MISMATCH`) prevent feeding a `ft³/s` discharge series to a model
  trained on `m³/h` consumption.
* The scaler is never shared: each registry entry embeds its own
  `mean`/`scale` vectors, computed once on the training split.

---

## 4. Forecasting semantics (honest scope)

The research models are **one-step-ahead** regressors: they map a window of
`sequence_length` rows (24, 48 or 72 hours for KIT; 24/48/72 days for USGS) to
the next target value. The application therefore supports exactly:

* horizon = **1 step** (one hour for KIT, one day for USGS). Any other horizon
  is rejected with `UNSUPPORTED_HORIZON` (HTTP 409) instead of being silently
  extrapolated.
* Recursive multi-step forecasting is **not** implemented. It would compound
  its own errors and needs a separate validation protocol; doing it quietly
  would misrepresent the model.

Three input sources are offered, each with its own validation:

| `inputSource` | Where the window comes from | Validation |
| --- | --- | --- |
| `SERIES` | `GET /api/series/{id}/window` on measurement-service (last N rows) | count, strict hourly/daily grid, no missing feature value, feature order, target, unit |
| `EXPLICIT` | rows supplied in the request body | exact row count, ISO timestamps, grid, value count per row |
| `REFERENCE_SNAPSHOT` | the researched reference timeline shipped with ai-inference | ai-inference refuses if the snapshot is short or has a DST gap (`REFERENCE_WINDOW_REJECTED`, HTTP 409) |
| `REFERENCE_LIVE` | same, plus a best-effort append of newer USGS NWIS rows (cached) | live rows are validated; if NWIS is unavailable the reason is reported in the response |

No missing observation is ever interpolated or extrapolated by a service.

---

## 5. Sequences

### 5.1 Data import

```mermaid
sequenceDiagram
    autonumber
    participant U as Operator (dashboard)
    participant M as measurement-service
    participant DB as PostgreSQL (measurement.*)

    U->>M: POST /api/data/import (multipart: CSV/JSON + dataset, variable, unit, frequency, source)
    M->>M: parse (CSV or JSON) → rows
    M->>M: validate header, timestamps, grid, unit column, missing values
    alt invalid file
        M-->>U: 422 VALIDATION_ERROR / 409 FREQUENCY_MISMATCH (line numbers, details)
    else valid
        M->>DB: upsert dataset, create or extend series, insert observations (batch)
        M->>DB: refresh series statistics (count, min/max/mean, coverage)
        M-->>U: 201 ImportResult (seriesId, inserted/skipped rows, coverage)
    end
```

Import rules enforced server-side (mirrored by client-side checks in the UI):
column presence, ISO-8601 timestamps, strictly regular grid for the declared
frequency, one unit, no duplicate instants, DST policy (`allowDstGap` for the
KIT spring-forward hours), and optional `skipInvalidRows` for lenient bulk
loads (skipped lines are reported, never silently dropped).

### 5.2 Forecast generation

```mermaid
sequenceDiagram
    autonumber
    participant U as Operator (dashboard)
    participant F as forecast-service
    participant M as measurement-service
    participant A as ai-inference
    participant DB as PostgreSQL (forecast.*)
    participant N as alert-service

    U->>F: POST /api/predictions {seriesId, model, modelId?, sequenceLength, horizon=1, inputSource}
    F->>F: reject non-deployable models / horizon ≠ 1
    F->>M: GET /api/series/{id}
    M-->>F: dataset name, variable, unit, frequency
    F->>F: derive dataset key, resolve compatible ModelVersion (feature order, scaler, seq len)
    F->>F: unit / target / feature-order guards
    F->>DB: INSERT Prediction (status=PENDING)
    alt inputSource = SERIES
        F->>M: GET /api/series/{id}/window?size=N
        M-->>F: rows (timestamps + ordered features)
        F->>F: validate grid, count, missing values
    else inputSource = REFERENCE_*
        F->>A: (delegated below)
    end
    F->>A: POST /predict {model_id, timestamps[], values[][]}
    A->>A: load artifact + training scaler → scale → forward pass → inverse scale
    A-->>F: {prediction[], prediction_timestamps[], latency_ms, model_version, history_used}
    F->>DB: UPDATE Prediction (COMPLETED, values, latencies)
    F-)N: POST /api/evaluations/forecast/{id} (best effort)
    F-->>U: 201 Prediction (values, model, version, horizon, latency)
```

Failure semantics (all verified by tests):

| Situation | HTTP | Stored row | Code |
| --- | --- | --- | --- |
| not enough history / irregular grid / missing value | 409 | **removed** (never existed) | `INSUFFICIENT_HISTORY`, `FREQUENCY_MISMATCH`, `MISSING_FEATURE_VALUE` |
| model not compatible with the dataset | 409 | removed | `INCOMPATIBLE_MODEL`, `UNIT_MISMATCH`, `TARGET_MISMATCH`, `FEATURE_MISMATCH` |
| ai-inference down / timeout | 503 | kept as `FAILED` (audit trail) | `INFERENCE_UNAVAILABLE` |
| ai-inference rejects the window | 502 | kept as `FAILED` | `INFERENCE_REJECTED` |
| reference window unusable | 409 | removed | `REFERENCE_WINDOW_REJECTED` |

### 5.3 Alert generation

```mermaid
sequenceDiagram
    autonumber
    participant S as measurement-/forecast-service
    participant E as alert-service
    participant DB as PostgreSQL (alert.*)
    participant N as Notifier (console / webhook)

    Note over E: two entry points
    S->>E: POST /api/evaluations/forecast/{predictionId}   (after a forecast)
    E->>E: (scheduled) sweep every ALERT_POLL_INTERVAL_MS  (measurement rules)
    E->>E: load enabled rules for the series + metric (MEASUREMENT / FORECAST)
    E->>E: compare value with upper/lower thresholds → severity (WARNING | CRITICAL)
    E->>DB: dedup lookup (series + metric + direction + time bucket)
    alt duplicate within bucket or acknowledged within ALERT_DEDUP_SUPPRESS_HOURS
        E-->>E: skip (no new row, counted as suppressed)
    else new event
        E->>DB: INSERT Alert (status=OPEN, severity, value, threshold, observedAt)
        E->>DB: INSERT Notification rows per configured channel
        E->>N: deliver (console log, webhook JSON)
    end
    E->>DB: resolve OPEN alerts whose condition no longer holds
```

Measured violations (`source=MEASUREMENT`) and predicted warnings
(`source=FORECAST`) are separate metric types, separate dedup buckets and
separate alert rows; the dashboard renders them with different labels so a
prediction is never presented as a measurement.

---

## 6. Cross-cutting decisions

| Concern | Decision | Rationale / trade-off |
| --- | --- | --- |
| **Contracts** | JSON REST, versioned paths under `/api`; OpenAPI 3 (`/v3/api-docs`, `/swagger-ui.html`) per Spring service and `/docs` on FastAPI | code-first contracts, no code generation step to keep in sync |
| **Errors** | one `ApiError` body `{timestamp, status, code, message, path, details, violations}` from `aquasmart-common` | the UI can render field-level violations and line numbers |
| **Security** | HTTP Basic, two accounts from environment (`viewer` = GET, `operator` = writes via `ROLE_OPERATOR`), stateless sessions, password disabled if unset (BCrypt placeholder) | minimal and honest for a local MVP; no secrets in source |
| **Timeouts** | `RestClient` per upstream: connect 2 s, read 30–60 s (inference 60 s), overridable by env | a hung ai-inference must not hang the dashboard |
| **Big data in DB** | observations are rows (BIGINT identity, indexed on `(series_id, observed_at)`); model files stay on disk in `ai-inference/artifacts` and only metadata lives in `forecast.model_versions` | keeps PostgreSQL small and backups fast |
| **Artifacts** | `registry.json` + `.npz` per model version, both SHA-256 checked against the original checkpoints | traceable provenance chain checkpoint → artifact |
| **Frontend data** | TanStack Query, typed API modules, abort + timeout per request, explicit loading/empty/error states | every card shows real data or an honest empty state, never a fabricated number |
| **Observability** | `/actuator/health` (+ liveness/readiness probes), `/api/health` aggregate view, per-request latency stored on each prediction | latency is measured, not estimated |

---

## 7. Known limitations (stated, not hidden)

1. **One-step horizon only** — no recursive multi-step forecasting.
2. **Shared PostgreSQL instance** — logical isolation (schema ownership) only.
3. **Basic authentication** — adequate for local/demo, not for the public
   internet (no TLS, no token rotation, no RBAC beyond two roles).
4. **Live USGS access is best effort** — NWIS latency is ~30 s; the live path
   is cached and never required for a demo.
5. **Alert delivery** — console log by default, optional webhook; e-mail is a
   documented stub.
6. **No message broker** — the forecast → alert hand-over is a REST call with a
   retry-free best effort, plus a scheduled sweep that re-evaluates state.
7. The application is **not production-ready** merely because it runs locally.

---

## 8. Related documents

* [IMPLEMENTATION_PLAN.md](IMPLEMENTATION_PLAN.md) — what was done, phase by phase.
* [MODEL_INTEGRATION.md](MODEL_INTEGRATION.md) — registry schema, export, equivalence.
* [DATABASE_SCHEMA.md](DATABASE_SCHEMA.md) — tables, indexes, constraints.
* [API_DOCUMENTATION.md](API_DOCUMENTATION.md) — every endpoint with examples.
* [DEPLOYMENT_GUIDE.md](DEPLOYMENT_GUIDE.md) — Docker Compose and local runs.
* [DEMO_SCENARIO.md](DEMO_SCENARIO.md) — the 10-minute oral demo script.
