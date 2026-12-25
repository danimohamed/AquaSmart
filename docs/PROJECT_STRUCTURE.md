# AquaSmart (application) — Project Structure

> **Scope: original application.** This document describes the baseline before JWT and event delivery. Use the [current deployment and API notes](COMPOSE.md) and [project README](../README.md) for current commands, roles, ports and new services.

The runnable application: four services, a dashboard, deployment assets and the
runtime copy of the inference artifacts. The scientific project is its sibling,
[`../AquaSmart_DL`](../AquaSmart_DL).

```
AquaSmart/
├── measurement-service/        # Java 21 / Spring Boot 3.5 — schema `measurement`
│   ├── src/main/java/com/aquasmart/measurement/{api,service,repository,domain}/
│   ├── src/main/resources/db/migration/V1__measurement_schema.sql
│   ├── src/test/java/…          # 33 tests (import validation, REST, window, persistence)
│   └── Dockerfile
├── forecast-service/           # Java 21 / Spring Boot 3.5 — schema `forecast`
│   ├── src/main/java/com/aquasmart/forecast/{api,client,domain,repository,service}/
│   ├── src/main/resources/db/migration/V1__forecast_schema.sql
│   ├── src/test/java/…          # 19 tests (workflow, contracts, guards)
│   └── Dockerfile
├── alert-service/              # Java 21 / Spring Boot 3.5 — schema `alert`
│   ├── src/main/java/com/aquasmart/alert/{api,client,domain,service}/
│   ├── src/main/resources/db/migration/V1__alert_schema.sql
│   ├── src/test/java/…          # 22 tests (thresholds, dedup, REST, acknowledgement)
│   └── Dockerfile
├── backend/                    # Maven reactor
│   ├── pom.xml                 # parent POM; modules: aquasmart-common + ../*-service
│   └── aquasmart-common/       # shared web layer: security, errors, OpenAPI, Jackson
├── ai-inference/               # Python 3.12 / FastAPI
│   ├── aquasmart_inference/    # main, service, registry, model_runtime, preprocessing,
│   │                           # reference_data, live_data, features, config, errors
│   ├── artifacts/              # registry.json, models/*.npz (18), train_stats, equivalence report
│   ├── artifacts_manifest.json # SHA-256 of every runtime file + research sources
│   ├── reference/              # researched reference series (+ provenance .meta.json)
│   ├── scripts/                # build_registry, verify_equivalence, export_reference_csv,
│   │                           # smoke_test, sync_artifacts  ← the only link to AquaSmart_DL
│   ├── tests/                  # 88 tests (incl. artifact integrity + isolated-runtime test)
│   ├── Dockerfile
│   └── requirements*.txt
├── frontend/                   # React 19 + TypeScript + Vite 8 + Tailwind 4
│   ├── src/{api,app,components,pages,lib,theme,styles}/
│   ├── tests/                  # 64 tests (vitest + testing-library)
│   ├── nginx/default.conf      # same-origin gateway: /measurement /forecast /alert
│   └── Dockerfile
├── infrastructure/
│   ├── docker-compose.yml      # postgres, ai-inference, three services, frontend
│   ├── .env.example            # template (no credentials)
│   ├── RUNNING.md              # local-process procedure
│   └── e2e-artifacts/          # screenshots and response bodies of the verified runs
├── docs/
│   ├── ARCHITECTURE.md         # services, ownership, sequence diagrams, limitations
│   ├── API_DOCUMENTATION.md    # every endpoint with request/response examples
│   ├── DATABASE_SCHEMA.md      # tables, constraints, indexes
│   ├── MODEL_INTEGRATION.md    # registry, artifact contract, sync mechanism, equivalence
│   ├── DEPLOYMENT_GUIDE.md     # Docker Compose and local processes, env reference
│   ├── DEMO_SCENARIO.md        # 10-minute defence script with real numbers
│   ├── IMPLEMENTATION_PLAN.md  # phase-by-phase report
│   └── PROJECT_STRUCTURE.md    # ← this file
├── docker-compose.yml          # thin pointer to infrastructure/docker-compose.yml
└── README.md
```

## Dependencies between folders

```
backend/ (parent POM) ──▶ measurement-service/, forecast-service/, alert-service/
                          each service <parent><relativePath>../backend/pom.xml</relativePath>

infrastructure/docker-compose.yml ──▶ build context ".." (this folder)
    measurement-service/Dockerfile   copies backend/pom.xml, backend/aquasmart-common, measurement-service/
    ai-inference/Dockerfile          copies this folder's ai-inference/ (self-contained)
    frontend/Dockerfile              copies this folder's frontend/

ai-inference/artifacts + ai-inference/reference ──▶ produced by scripts/sync_artifacts.py
                                                    from ../AquaSmart_DL (optional, offline)
```

## Running

* Docker: `docker compose -f infrastructure/docker-compose.yml --env-file infrastructure/.env up -d --build`
* Local: [`../infrastructure/RUNNING.md`](../infrastructure/RUNNING.md)
* Tests:

```bash
cd backend && mvn -B -pl ../measurement-service,../forecast-service,../alert-service -am test
cd ai-inference && python -m pytest tests -q && python -m scripts.sync_artifacts verify
cd frontend && npm test && npm run build
```

## Rules kept during the split

* No service imports code from `AquaSmart_DL`; the only contact point is the
  artifact export/verify tooling.
* Inference works with `AquaSmart_DL` absent (verified by
  `tests/test_artifact_manifest.py::test_runtime_copy_serves_without_the_research_project`).
* Nothing scientific (datasets, results, notebooks, reports) is stored here:
  the runtime copies under `ai-inference/` are inference inputs only and are
  checksummed against their sources.
