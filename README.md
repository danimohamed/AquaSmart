# AquaSmart — water-resource forecasting application

[![Java 21](https://img.shields.io/badge/Java-21-orange)](backend/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5-6DB33F)](backend/)
[![React 19](https://img.shields.io/badge/React-19-61DAFB)](frontend/)
[![FastAPI](https://img.shields.io/badge/FastAPI-numpy-009688)](ai-inference/)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16+-336791)](docs/DATABASE_SCHEMA.md)
[![Tests](https://img.shields.io/badge/tests-74%20Java%20%2B%2088%20Python%20%2B%2064%20frontend-success)](#build-and-test)
[![Rapport](https://img.shields.io/badge/rapport%20de%20r%C3%A9alisation-PDF-D32F2F)](report/rapport-de-realisation.pdf)
[![GitHub](https://img.shields.io/badge/GitHub-danimohamed%2FAquaSmart-181717?logo=github)](https://github.com/danimohamed/AquaSmart)

Runnable microservices application that serves the LSTM/TCN models trained in the
sibling research project [`../AquaSmart_DL`](../AquaSmart_DL): measurement
storage, one-step forecasting, threshold alerts and a dashboard.

> 🎓 **Projet réalisé dans le cadre du module _Deep Learning et JEE_ (S9)**
> par **AHMED BENIDAR**, **DANI MOHAMED** et **HAMZA SIMOU**.
> Rapport de réalisation : [`report/rapport-de-realisation.pdf`](report/rapport-de-realisation.pdf)
> · Dépôt : <https://github.com/danimohamed/AquaSmart>

> The models, scalers, datasets and scientific results live in **AquaSmart_DL**.
> This project consumes a **self-contained runtime copy** of the inference
> artifacts (`ai-inference/artifacts`, `ai-inference/reference`) and never
> retrains or modifies anything scientific. See
> [`docs/MODEL_INTEGRATION.md`](docs/MODEL_INTEGRATION.md).

```
┌──────────────┐  /measurement/*   ┌────────────────────┐   ┌──────────────┐
│  dashboard   │  /forecast/*      │ measurement-service│   │  PostgreSQL  │
│ React + nginx│──/alert/*────────▶│ forecast-service   │──▶│ measurement. │
└──────────────┘                   │ alert-service      │   │ forecast.    │
                                   │ (Spring Boot 3.5)  │   │ alert.       │
                                   └─────────┬──────────┘   └──────────────┘
                                             │ REST
                                             ▼
                                   ┌────────────────────┐
                                   │ ai-inference       │
                                   │ FastAPI + numpy    │
                                   │ 18 LSTM/TCN .npz   │
                                   └────────────────────┘
```

## Layout

| Path | Content |
| --- | --- |
| `measurement-service/` | Java 21 / Spring Boot — CSV/JSON import, validation, series and observation queries (schema `measurement`) |
| `forecast-service/` | Java 21 / Spring Boot — model registry, window validation, inference call, prediction archive, comparison (schema `forecast`) |
| `alert-service/` | Java 21 / Spring Boot — threshold rules, evaluation, deduplication, acknowledgement, notifications (schema `alert`) |
| `backend/` | Maven reactor: parent POM + shared `aquasmart-common` module |
| `ai-inference/` | FastAPI service, numpy artifacts, researched reference series, sync tooling |
| `frontend/` | React 19 + TypeScript + Vite dashboard and nginx gateway |
| `docs/` | Architecture, API, database schema, model integration, deployment, demo, screenshots |
| `report/` | Rapport de réalisation (LaTeX source + PDF) |
| `docker-compose.yml` | Full local/demo stack (PostgreSQL, ai-inference, three services, nginx frontend) |

```
├── AquaSmart/              ← this project (application)
└── AquaSmart_DL/          ← research project (models, data, results)
```

## Run everything (Docker Compose)

```bash
# 1. one env file at the project root — the three passwords are the only secrets
cp .env.example .env
# 2. build and start every service
docker compose --env-file .env up -d --build
# dashboard http://localhost:8080 · Swagger :8081 :8082 :8083 · FastAPI docs :8000
```

Local processes (no Docker) are documented in
[`docs/DEPLOYMENT_GUIDE.md`](docs/DEPLOYMENT_GUIDE.md) §2. The Compose topology
(postgres, ai-inference, three Spring services, nginx frontend) is described in
[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) §2.

## Realization — the application running

End-to-end run against a real PostgreSQL instance with the three datasets
(KIT consumption 46,026 rows, USGS Potomac discharge 3,652 rows, Jena climate
70,129 rows). Every number below comes from the live services, not from a mock.

| Operational overview | Series detail (KIT consumption) |
| --- | --- |
| [![Dashboard](docs/screenshots/dashboard.png)](docs/screenshots/dashboard.png) | [![Series](docs/screenshots/series-detail.png)](docs/screenshots/series-detail.png) |

| Forecast result — TCN, window 48 | Actual vs predicted (backtest) |
| --- | --- |
| [![Forecast](docs/screenshots/forecast-done.png)](docs/screenshots/forecast-done.png) | [![Comparison](docs/screenshots/comparison.png)](docs/screenshots/comparison.png) |

| Threshold alerts | Model registry (18 LSTM/TCN versions) |
| --- | --- |
| [![Alerts](docs/screenshots/alerts.png)](docs/screenshots/alerts.png) | [![Models](docs/screenshots/models.png)](docs/screenshots/models.png) |

| Import with validation | System health |
| --- | --- |
| [![Import](docs/screenshots/import.png)](docs/screenshots/import.png) | [![Health](docs/screenshots/health-fixed.png)](docs/screenshots/health-fixed.png) |

Verified results of the run:

```
import  KIT 46,026 rows / USGS 3,652 / Jena 70,129  → PostgreSQL (685,963 observations)
forecast TCN-48 KIT "SERIES"        → 1,573.64 m³/h, 2.39 ms inference
forecast LSTM-48 KIT "SERIES"       → 1,550.76 m³/h, 6.44 ms inference
backtest TCN-48 (before 2021-03-01) → 1,357.37 m³/h vs actual 1,376.00 → MAE 18.63, MAPE 1.35 %
alert   forecast rule 1,500/2,000   → WARNING, occurrences 2 → deduplicated, then ACKNOWLEDGED
alert   measurement rule 2,000      → WARNING "Measured value 2096.0 m³/h"
health  all dependencies UP, 18 models mirrored
```

A 10-minute oral demo script reproducing this exact flow lives in
[`docs/DEMO_SCENARIO.md`](docs/DEMO_SCENARIO.md); the phase-by-phase delivery
report is [`docs/IMPLEMENTATION_PLAN.md`](docs/IMPLEMENTATION_PLAN.md) and the
PDF is [`report/rapport-de-realisation.pdf`](report/rapport-de-realisation.pdf).

## Build and test

```bash
# Java services (H2 in-memory, no Docker required) — 74 tests
cd backend && mvn -B -pl ../measurement-service,../forecast-service,../alert-service -am test

# ai-inference — 88 tests, including artifact integrity and an isolated-runtime test
cd ai-inference && python -m pytest tests -q
python -m scripts.sync_artifacts verify        # runtime artifacts match the manifest

# frontend — 64 tests + type check + production build
cd frontend && npm ci && npm test && npm run build
```

## Model artifacts

`ai-inference` ships everything inference needs; the research project is only
required by the optional rebuild tools.

```bash
cd ai-inference
python -m scripts.sync_artifacts verify                    # integrity of the runtime copy
python -m scripts.sync_artifacts check --research-root ../AquaSmart_DL   # also re-hash the sources
python -m scripts.sync_artifacts export --research-root ../AquaSmart_DL --build  # regenerate (needs torch)
```

`artifacts_manifest.json` records the SHA-256 of every runtime file and of the
research files it derives from. Details, model IDs and provenance:
[`docs/MODEL_INTEGRATION.md`](docs/MODEL_INTEGRATION.md).

## Honest scope

* The deployed models are **one-step-ahead** (horizon = 1); multi-step
  forecasting is refused rather than approximated.
* Only **LSTM and TCN** are deployable; Persistence and Random Forest remain
  research comparisons.
* The Jena dataset is a **meteorological proxy**, never presented as water data.
* HTTP Basic over plain HTTP and one shared PostgreSQL instance (schema-level
  isolation): a demo/MVP deployment, **not** production-ready
  (`docs/ARCHITECTURE.md` §7).
