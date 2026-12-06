# AquaSmart — water-resource forecasting application

Runnable microservices application that serves the LSTM/TCN models trained in the
sibling research project [`../AquaSmart_DL`](../AquaSmart_DL): measurement
storage, one-step forecasting, threshold alerts and a dashboard.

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
| `infrastructure/` | `docker-compose.yml`, `.env.example`, run notes, end-to-end artifacts |
| `docs/` | Architecture, API, database schema, model integration, deployment, demo |

```
├── AquaSmart/              ← this project (application)
└── AquaSmart_DL/          ← research project (models, data, results)
```

## Run everything (Docker Compose)

```bash
cp infrastructure/.env.example infrastructure/.env     # set the three passwords
docker compose -f infrastructure/docker-compose.yml --env-file infrastructure/.env up -d --build
# dashboard http://localhost:8080 · Swagger :8081 :8082 :8083 · FastAPI docs :8000
```

Local processes (no Docker) are documented in
[`infrastructure/RUNNING.md`](infrastructure/RUNNING.md) and
[`docs/DEPLOYMENT_GUIDE.md`](docs/DEPLOYMENT_GUIDE.md) §2.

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
