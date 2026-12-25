# AquaSmart — Database Schema

> **Scope: original application.** This document describes the baseline before JWT and event delivery. Use the [current deployment and API notes](COMPOSE.md) and [project README](../README.md) for current commands, roles, ports and new services.

**Engine:** PostgreSQL 16
**Migrations:** Flyway (one directory per service, `src/main/resources/db/migration`)

---

## 1. Ownership model

One PostgreSQL **instance** (and one **database**, `aquasmart`) is used by the
three Spring services, but each service owns a **schema** and migrates it
independently. There is **no cross-schema foreign key** and no cross-schema
`SELECT`: an identifier owned by another service is stored as a plain UUID and
resolved through REST.

| Schema | Owner | Created by | Tables |
| --- | --- | --- | --- |
| `measurement` | measurement-service | `V1__measurement_schema.sql` | `datasets`, `measurement_series`, `observations`, `import_jobs` |
| `forecast` | forecast-service | `V1__forecast_schema.sql` | `model_versions`, `predictions`, `prediction_values` |
| `alert` | alert-service | `V1__alert_schema.sql` | `alert_rules`, `alerts`, `notifications` |

Flyway creates a schema if it does not exist (`spring.flyway.schemas=<schema>`,
`default-schema=<schema>`). `flyway_schema_history` is written in each schema.

Conventions applied everywhere: **UUID primary keys** (except append-only
child rows, which use `BIGINT IDENTITY` for compactness and ordering),
`TIMESTAMP WITH TIME ZONE` for all instants, `NUMERIC(18,6)` for measured or
predicted physical values, `created_at`/`updated_at` with `DEFAULT now()`,
explicit `CHECK` constraints on every enum-like column and `UNIQUE`
constraints for natural keys.

---

## 2. `measurement` schema

```mermaid
erDiagram
    datasets ||--o{ measurement_series : "has"
    measurement_series ||--o{ observations : "records"
    import_jobs ||--o{ observations : "produced (audit, no FK enforced)"
```

### `datasets`

| Column | Type | Notes |
| --- | --- | --- |
| `id` | UUID PK | |
| `name` | VARCHAR(120) | natural key — **unique index `idx_datasets_name`** |
| `description` | VARCHAR(500) | free text shown in the UI |
| `source` | VARCHAR(200) | e.g. `USGS NWIS 01646500`, `KIT Zenodo` |
| `created_at` | TIMESTAMPTZ | |

### `measurement_series`

One row per (dataset, variable). A multivariate dataset such as KIT yields
several series (`Consumption`, `Temperature`, `Rain`, `Sun`); the one with
`is_target = true` is the variable the models predict.

| Column | Type | Notes |
| --- | --- | --- |
| `id` | UUID PK | |
| `dataset_id` | UUID → `datasets.id` | FK, `NOT NULL` |
| `variable` | VARCHAR(120) | physical variable name, e.g. `Consumption` |
| `unit` | VARCHAR(40) | shown verbatim: `m³/h`, `ft³/s`, `°C` |
| `dataset_kind` | VARCHAR(40) | `CHECK IN ('WATER_CONSUMPTION','RIVER_DISCHARGE','METEOROLOGICAL_PROXY')` |
| `frequency` | VARCHAR(10) | `CHECK IN ('PT15M','PT30M','PT1H','PT6H','P1D')` |
| `is_target` | BOOLEAN | exactly one target per dataset in practice |
| `value_min` / `value_max` / `value_mean` / `value_stddev` | DOUBLE PRECISION | refreshed on import, served by `/statistics` |
| `observation_count` | BIGINT | |
| `start_at` / `end_at` | TIMESTAMPTZ | coverage |
| `skipped_rows` | INTEGER | rows ignored by a lenient import |
| `created_at` / `updated_at` | TIMESTAMPTZ | |
| **constraints** | | `UNIQUE (dataset_id, variable)`; indexes on `dataset_kind`, `variable` |

### `observations`

| Column | Type | Notes |
| --- | --- | --- |
| `id` | BIGINT IDENTITY PK | |
| `series_id` | UUID → `measurement_series.id` | FK |
| `observed_at` | TIMESTAMPTZ | |
| `value_num` | NUMERIC(18,6) | the measurement |
| `import_job_id` | UUID | audit link, nullable |
| `created_at` | TIMESTAMPTZ | |
| **constraints** | | `UNIQUE (series_id, observed_at)` — index also serves range scans; plus `idx_obs_observed_at` for global scans |

The unique constraint is what makes a re-import fail with `409
DATA_INTEGRITY_VIOLATION` instead of silently duplicating a time series.

### `import_jobs`

Audit of every import: `format` (`CHECK IN ('CSV','JSON','SNAPSHOT')`),
`file_name`, `total_rows`, `inserted_rows`, `skipped_rows`, `series_count`.

---

## 3. `forecast` schema

```mermaid
erDiagram
    model_versions ||--o{ predictions : "serves"
    predictions ||--|{ prediction_values : "contains"
```

### `model_versions` (the model registry, metadata only)

| Column | Type | Notes |
| --- | --- | --- |
| `id` | UUID PK | internal id used by the API |
| `model_key` | VARCHAR(80) | registry id, e.g. `tcn-instructor-seq48-v1` |
| `name` | VARCHAR(20) | `LSTM` or `TCN` (only deployable architectures) |
| `dataset_key` | VARCHAR(40) | `instructor` \| `usgs` \| `jena` |
| `dataset_name`, `dataset_kind` | | human label and physical kind |
| `architecture`, `sequence_length`, `forecast_horizon` | | e.g. `TCN dilated causal` / 48 / **1** |
| `feature_names` | TEXT (JSON) | **ordered** list — the inference contract |
| `feature_units` | TEXT (JSON) | per-feature unit map |
| `target`, `target_unit` | | e.g. `Consumption`, `m³/h` |
| `scaler_kind`, `scaler_mean`, `scaler_scale` | | JSON vectors, one per feature, from training |
| `version` | VARCHAR(40) | model version tag (`1.0.0`) |
| `artifact_location` | VARCHAR(400) | path inside `ai-inference` (**never** a blob) |
| `served_by` | VARCHAR(120) | `ai-inference` |
| `metrics` | TEXT (JSON) | MAE/RMSE/MAPE/R² copied from `results/**/metrics.json` |
| `trained_at`, `registered_at` | TIMESTAMPTZ | |
| **constraints** | | `UNIQUE (model_key, version)`; indexes on `dataset_key` and `(name, dataset_key, sequence_length, version)` |

### `predictions`

| Column | Type | Notes |
| --- | --- | --- |
| `id` | UUID PK | |
| `series_id` | UUID | **no FK** — owned by measurement-service |
| `model_version_id` | UUID → `model_versions.id` | FK |
| `model_name`, `model_version`, `dataset_key` | | denormalised for fast history queries |
| `horizon` | INTEGER | always 1 in this release |
| `sequence_length` | INTEGER | input window actually used |
| `history_start_at` / `history_end_at` | TIMESTAMPTZ | the window that was fed |
| `status` | VARCHAR(20) | `PENDING` → `COMPLETED` \| `FAILED` |
| `inference_latency_ms` | DOUBLE PRECISION | returned by ai-inference |
| `total_latency_ms` | DOUBLE PRECISION | measured by forecast-service |
| `input_source` | VARCHAR(40) | `SERIES` \| `EXPLICIT` \| `REFERENCE_SNAPSHOT` \| `REFERENCE_LIVE` |
| `requested_by` | VARCHAR(80) | authenticated account |
| `dataset_variable`, `dataset_unit` | | physical meaning at forecast time |
| `request_payload`, `history_snapshot` | TEXT | reproducibility |
| `error_code`, `error_message` | | populated on `FAILED` |
| `created_at`, `updated_at` | TIMESTAMPTZ | |
| **indexes** | | `(series_id, created_at DESC)`, `created_at DESC`, `status`, `(model_name, model_version)` |

### `prediction_values`

| Column | Type | Notes |
| --- | --- | --- |
| `id` | BIGINT IDENTITY PK | |
| `prediction_id` | UUID → `predictions.id` | FK |
| `step` | INTEGER | 1-based |
| `forecast_at` | TIMESTAMPTZ | the instant predicted |
| `value_num` | NUMERIC(18,6) | predicted value, back in physical units |
| `actual_value` | NUMERIC(18,6) | filled by `GET /comparison` when the observation exists |
| **constraints** | | `UNIQUE (prediction_id, step)`, index on `forecast_at` |

---

## 4. `alert` schema

```mermaid
erDiagram
    alert_rules ||--o{ alerts : "triggers"
    alerts ||--o{ notifications : "delivers"
```

### `alert_rules`

| Column | Type | Notes |
| --- | --- | --- |
| `id` | UUID PK | |
| `series_id`, `series_label`, `dataset_kind` | | series referenced by UUID |
| `metric` | VARCHAR(20) | `VALUE` \| `MEAN` \| `MAX` \| `MIN` (aggregation) |
| `event_source` | VARCHAR(20) | `MEASUREMENT` (measured) vs `FORECAST` (predicted) |
| `upper_warning`, `upper_critical`, `lower_warning`, `lower_critical` | NUMERIC(18,6) | optional; at least one required |
| `severity` | VARCHAR(20) | base severity when no direction is configured |
| `sustained_points` | INTEGER | consecutive violations required (debounce) |
| `unit` | VARCHAR(40) | unit of the thresholds (must match the series) |
| `evaluation_interval_minutes` | INTEGER | bucket length used for deduplication |
| `notify_webhook`, `notify_email`, `notify_console` | | notification preferences |
| `enabled` | BOOLEAN | |
| `created_at`, `updated_at` | TIMESTAMPTZ | |
| **constraints** | | `UNIQUE (series_id, metric, event_source)`; `CHECK` at least one threshold; `CHECK` warning < critical on each side |

### `alerts`

| Column | Type | Notes |
| --- | --- | --- |
| `id` | UUID PK | |
| `rule_id` | UUID → `alert_rules.id` | FK |
| `series_id`, `prediction_id` | UUID | `prediction_id` set for forecast alerts |
| `dedup_key` | VARCHAR(200) | `series\|metric\|source\|direction\|bucket` — **UNIQUE** |
| `severity` | VARCHAR(20) | `WARNING` \| `CRITICAL` |
| `status` | VARCHAR(20) | `OPEN` \| `ACKNOWLEDGED` \| `RESOLVED` |
| `metric`, `event_source`, `direction` | | `direction` ∈ `UPPER` \| `LOWER` |
| `threshold_value`, `observed_value`, `unit` | NUMERIC(18,6) / VARCHAR | both values are kept so the alert is self-explaining |
| `event_at`, `first_occurred_at`, `occurrences` | | repeated events update the existing row |
| `model`, `model_version` | | for forecast alerts |
| `message` | VARCHAR(500) | human-readable sentence |
| `acknowledged_at`, `acknowledged_by`, `resolved_at` | | lifecycle |
| `created_at`, `updated_at` | TIMESTAMPTZ | |
| **constraints / indexes** | | `UNIQUE (dedup_key)`; `(series_id, event_at DESC)`, `(status, severity)`, `created_at DESC` |

The `dedup_key` unique constraint is the *database-level* guarantee: even two
concurrent evaluations cannot create the same alert twice.

### `notifications`

| Column | Type | Notes |
| --- | --- | --- |
| `id` | UUID PK | |
| `alert_id` | UUID → `alerts.id` | FK |
| `channel` | VARCHAR(20) | `CONSOLE` \| `WEBHOOK` \| `EMAIL` |
| `recipient` | VARCHAR(200) | webhook URL or e-mail address |
| `status` | VARCHAR(20) | `SENT` \| `FAILED` \| `PENDING` (e-mail stub) |
| `detail` | VARCHAR(1000) | provider answer or error |
| `created_at` | TIMESTAMPTZ | |
| **indexes** | | `alert_id`, `created_at DESC` |

---

## 5. Size and retention notes

* Observations dominate the database: KIT ≈ 46 k rows/series, USGS ≈ 3.7 k,
  Jena ≈ 70 k per feature. `NUMERIC(18,6)` + indexes ≈ 60–80 bytes/row, i.e. a
  few MB per dataset — comfortably inside a demo container.
* Model artifacts (`.npz`, a few hundred kB each) are **not** in the database;
  only `artifact_location` is stored (`docs/ARCHITECTURE.md` §6).
* There is no retention job: `predictions`, `alerts` and `notifications` grow
  monotonically. A production deployment would partition `prediction_values`
  by month and archive resolved alerts.

---

## 6. Reproducing the schema

```bash
# fresh database, all three schemas migrated on start-up
docker compose -f infrastructure/docker-compose.yml --env-file infrastructure/.env up -d postgres measurement-service forecast-service alert-service

# inspect
docker exec -it aquasmart-postgres psql -U aquasmart -d aquasmart -c '\dn'
docker exec -it aquasmart-postgres psql -U aquasmart -d aquasmart -c '\dt measurement.*'
docker exec -it aquasmart-postgres psql -U aquasmart -d aquasmart -c 'select installed_rank, version, description, success from measurement.flyway_schema_history;'
```
