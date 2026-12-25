# AquaSmart — Deployment Guide

> **Scope: original application.** This document describes the baseline before JWT and event delivery. Use the [current deployment and API notes](COMPOSE.md) and [project README](../README.md) for current commands, roles, ports and new services.

Two supported ways to run the complete application:

* **A. Docker Compose** (one command, all six containers) — the reference
  deployment for a demo or a jury presentation.
* **B. Local processes** (Java services + Uvicorn + Vite) — fastest inner loop
  for development, no Docker BuildKit required.

---

## 0. Where things are


```
AquaSmart/                    run everything from here
├── backend/                  Maven reactor (parent POM + aquasmart-common)
├── measurement-service/ forecast-service/ alert-service/
├── ai-inference/             FastAPI + runtime artifacts (self-contained)
├── frontend/                 React dashboard + nginx gateway
├── infrastructure/           docker-compose.yml, .env.example, RUNNING.md
└── docs/                     this guide and the other application documents
```
All commands below are run from the **`AquaSmart/` project root**. The scientific project (`AquaSmart_DL/`) is a sibling directory and is only needed by the optional artifact-export tools.

---

## 0b. Prerequisites

| Tool | Version used | Needed for |
| --- | --- | --- |
| Docker Desktop (Compose v2) | 29.x / Compose v5 | mode A |
| JDK 21 | Temurin 21.0.7 | building/running the Spring services |
| Maven | 3.9 | building the reactor (`backend`) |
| Python | 3.13 (3.12 compatible) | ai-inference, research scripts |
| Node.js | 22+ | the dashboard |
| PostgreSQL | 16 | only for mode B without Docker |

Hardware: ~4 GB RAM free for the six containers; ai-inference is CPU-only
(pure numpy, no torch at runtime).

---

## 1. Mode A — Docker Compose

```bash
cp infrastructure/.env.example infrastructure/.env      # Windows: copy infrastructure\.env.example infrastructure\.env
# edit infrastructure/.env: set POSTGRES_PASSWORD, AQUASMART_API_PASSWORD,
#                  AQUASMART_API_ADMIN_PASSWORD (and change the ports if taken)
docker compose -f infrastructure/docker-compose.yml --env-file infrastructure/.env up -d --build
docker compose -f infrastructure/docker-compose.yml --env-file infrastructure/.env ps
```

What starts (dependency-ordered, all with health checks):

| Container | Image | Port (host) | Depends on (healthy) |
| --- | --- | --- | --- |
| `aquasmart-postgres` | `postgres:16-alpine` | `POSTGRES_PORT` (5432) | — |
| `aquasmart-ai-inference` | `ai-inference/Dockerfile` (context: project root) | `AI_INFERENCE_PORT` (8000) | — |
| `aquasmart-measurement-service` | `measurement-service/Dockerfile` (context: project root) | `MEASUREMENT_PORT` (8081) | postgres |
| `aquasmart-alert-service` | `alert-service/Dockerfile` (context: project root) | `ALERT_PORT` (8083) | postgres, measurement |
| `aquasmart-forecast-service` | `forecast-service/Dockerfile` (context: project root) | `FORECAST_PORT` (8082) | postgres, measurement, ai-inference, alert |
| `aquasmart-frontend` | `frontend/Dockerfile` (nginx) | `FRONTEND_PORT` (8080) | the three services |

* **Database** — Flyway creates the `measurement`, `forecast` and `alert`
  schemas on first start; data survives restarts in the named volume
  `aquasmart-pgdata`.
* **Live-data cache** — `aquasmart-live-cache` stores the USGS NWIS responses
  used by `REFERENCE_LIVE` forecasts (30 min TTL).
* **Frontend gateway** — nginx serves the SPA and proxies `/measurement/*`,
  `/forecast/*` and `/alert/*` to the containers, so the browser only ever talks
  to one origin (`http://localhost:8080`). ai-inference is **not** exposed to
  the browser.
* **Restart policy** — `unless-stopped` everywhere.

Open the dashboard: <http://localhost:8080> (Swagger UIs remain reachable on
8081/8082/8083, FastAPI docs on 8000).

Verify:

```bash
curl http://localhost:8080/healthz                     # ok
curl -u viewer:$AQUASMART_API_PASSWORD http://localhost:8081/actuator/health
curl -u viewer:$AQUASMART_API_PASSWORD http://localhost:8082/api/health
curl http://localhost:8000/health                      # models_available: 18
```

Stop / reset:

```bash
docker compose -f infrastructure/docker-compose.yml --env-file infrastructure/.env down
docker compose -f infrastructure/docker-compose.yml --env-file infrastructure/.env down -v   # also wipes the database
```

### First data in three commands

The reference series shipped with ai-inference can be exported to CSV and
imported (this is exactly what the demo scenario does):

```bash
cd ai-inference
python -m scripts.export_reference_csv --all --out ./exports

curl -u operator:$AQUASMART_API_ADMIN_PASSWORD -X POST http://localhost:8081/api/data/import \
  -F file=@exports/instructor_export.csv \
  -F "datasetName=Hourly Water Demand of a Mixed District (KIT / Siemens AG)" \
  -F datasetKind=WATER_CONSUMPTION -F targetVariable=Consumption -F unit=m3/h -F frequency=PT1H
```

Then in the dashboard: **Forecast → pick the KIT series → TCN → 48 steps → Run**.

---

## 2. Mode B — local processes

### 2.1 Database

Any PostgreSQL 14+ instance works. Flyway creates the schemas, so an empty
database is enough:

```sql
CREATE DATABASE aquasmart;
```

A throwaway cluster without installing a service (verified on Windows):

```bash
initdb -D %TEMP%\aquasmart-pg -U aquasmart --auth=trust --encoding=UTF8 --locale=C
pg_ctl -D %TEMP%\aquasmart-pg -o "-p 55434" -l %TEMP%\aquasmart-pg.log start
psql -h 127.0.0.1 -p 55434 -U aquasmart -d postgres -c "CREATE DATABASE aquasmart"
```

### 2.2 ai-inference

```bash
cd ai-inference
pip install -r requirements.txt          # fastapi, uvicorn, numpy, pandas, pyarrow
python -m uvicorn aquasmart_inference.main:app --host 127.0.0.1 --port 8000
```

### 2.3 Spring services

```bash
cd backend
mvn -B -pl .,aquasmart-common install -DskipTests
mvn -B -pl measurement-service,forecast-service,alert-service -am -DskipTests package
```

Environment used by all three (PowerShell syntax):

```powershell
$env:SPRING_DATASOURCE_URL='jdbc:postgresql://127.0.0.1:55434/aquasmart'
$env:SPRING_DATASOURCE_USERNAME='aquasmart'
$env:SPRING_DATASOURCE_PASSWORD='<password>'
$env:AQUASMART_API_USER='viewer';        $env:AQUASMART_API_PASSWORD='<viewer password>'
$env:AQUASMART_API_ADMIN_USER='operator'; $env:AQUASMART_API_ADMIN_PASSWORD='<operator password>'
```

Extra per service:

| Service | Command | Extra environment |
| --- | --- | --- |
| measurement | `java -jar measurement-service/target/measurement-service-1.0.0.jar` | — |
| alert | `java -jar alert-service/target/alert-service-1.0.0.jar` | `MEASUREMENT_SERVICE_URL`, `FORECAST_SERVICE_URL`, `ALERT_POLL_ENABLED` |
| forecast | `java -jar forecast-service/target/forecast-service-1.0.0.jar` | `MEASUREMENT_SERVICE_URL`, `AI_INFERENCE_URL`, `ALERT_SERVICE_URL` |

### 2.4 Frontend

```bash
cd frontend
npm ci
VITE_API_USER=operator VITE_API_PASSWORD=<operator password> npm run dev
```

The dev server proxies `/measurement/api`, `/forecast/api` and `/alert/api` to
8081/8082/8083 (see `vite.config.ts`); the SPA keeps working on page reload of
a deep link because `/forecast` alone is no longer a proxy prefix.

Production build: `npm run build` → `dist/` (served by any static server).

---

## 3. Configuration reference

Every value comes from the environment; nothing is hard-coded.

| Variable | Default | Used by |
| --- | --- | --- |
| `SPRING_DATASOURCE_URL` / `_USERNAME` / `_PASSWORD` | `jdbc:postgresql://localhost:5432/aquasmart` | all Spring services |
| `AQUASMART_API_USER` / `_PASSWORD` | `viewer` / *(blank = account disabled)* | all Spring services |
| `AQUASMART_API_ADMIN_USER` / `_PASSWORD` | `operator` / *(blank = writes disabled)* | all Spring services |
| `SERVER_PORT` | 8081 / 8082 / 8083 | per service |
| `MEASUREMENT_SERVICE_URL` | `http://localhost:8081` | forecast, alert |
| `FORECAST_SERVICE_URL` | `http://localhost:8082` | alert |
| `ALERT_SERVICE_URL` | `http://localhost:8083` | forecast |
| `AI_INFERENCE_URL` | `http://localhost:8000` | forecast |
| `AI_INFERENCE_TIMEOUT_MS` | `60000` | forecast |
| `AQUASMART_HTTP_CONNECT_TIMEOUT_MS` / `_READ_TIMEOUT_MS` | 2000 / 60000 (30000 for alert) | forecast, alert |
| `FORECAST_REGISTRY_IMPORT` | `true` | forecast (mirror the AI registry on start-up) |
| `FORECAST_DEFAULT_MODEL` / `_SEQUENCE_LENGTH` / `_SOURCE` | `lstm` / `48` / `snapshot` | forecast |
| `ALERT_POLL_ENABLED` / `_POLL_INTERVAL_MS` / `_POLL_WINDOW_MINUTES` | `true` / `60000` / `30` | alert |
| `ALERT_DEDUP_SUPPRESS_HOURS` | `12` | alert |
| `ALERT_NOTIFIER_CONSOLE` / `_WEBHOOK_URL` | `true` / *(empty)* | alert |
| `AQUASMART_ALLOW_ONLINE_DATA` | `true` | ai-inference (`REFERENCE_LIVE`) |
| `VITE_API_USER` / `VITE_API_PASSWORD` | `viewer` / *(empty)* | frontend build |
| `POSTGRES_DB` / `_USER` / `_PASSWORD` / `_PORT` | `aquasmart` / `aquasmart` / *(required)* / 5432 | compose |

`.env` files are git-ignored; `infrastructure/.env.example` is the template and contains
no working credentials.

---

## 4. Running the test suites

```bash
# Spring services (H2 in-memory, no Docker needed) — 74 tests
cd backend && mvn -B test

# ai-inference (numpy/torch equivalence included) — 76 tests
cd ai-inference && python -m pytest tests -q

# frontend — 64 tests + type check
cd frontend && npm test && npx tsc -b tsconfig.app.json

# research pipeline (unchanged, must stay green)
python -m pytest tests -q            # 40 tests
```

The full end-to-end run (import → forecast → alert) executed against a real
PostgreSQL instance is described in [`DEMO_SCENARIO.md`](DEMO_SCENARIO.md) and
was recorded in `infrastructure/e2e-artifacts/`.

---

## 5. Troubleshooting

| Symptom | Cause / fix |
| --- | --- |
| `Docker Desktop is unable to start` / `read-only file system` in `init.log` | the Docker VM disk is full (the host disk, not the compose volumes): free space on `C:`, then Docker Desktop → *Troubleshoot → Clean / purge data* if the read-only state persists, and restart the app |
| 401 on every API call | blank password: set `AQUASMART_API_PASSWORD` / `VITE_API_PASSWORD` (an unset password disables the account by design) |
| 403 on imports/forecasts/alerts | the account is `viewer`; writes need the `operator` account |
| Dashboard shows "service unreachable" | the Vite proxy target or the nginx upstream is down — check `docker compose ps` / the service log |
| Forecast returns `409 INSUFFICIENT_HISTORY` | fewer observations than the window (24/48/72); import more data or pass a `beforeTimestamp` |
| Forecast returns `409 INCOMPATIBLE_MODEL` | the series' dataset is not the model's dataset (KIT ≠ USGS ≠ Jena) |
| Forecast returns `409 FREQUENCY_MISMATCH` | the window has a hole: the service never interpolates |
| `503 INFERENCE_UNAVAILABLE` | ai-inference is down or slower than `AI_INFERENCE_TIMEOUT_MS` |
| `409 REFERENCE_WINDOW_REJECTED` | the reference snapshot has a DST gap for that window; use series history or SNAPSHOT |

---

## 6. Scope of this deployment

This is a **demo/MVP deployment**: HTTP Basic over plain HTTP, one shared
PostgreSQL instance (logical schema isolation only), no TLS termination, no
secrets manager, no autoscaling. It is *not* production-ready; see
[`ARCHITECTURE.md`](ARCHITECTURE.md) §7.
