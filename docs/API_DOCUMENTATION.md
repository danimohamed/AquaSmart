# AquaSmart — API Documentation

> **Scope: original application.** This document describes the baseline before JWT and event delivery. Use the [current deployment and API notes](COMPOSE.md) and [project README](../README.md) for current commands, roles, ports and new services.

Live, always-in-sync references:

| Service | Swagger UI | OpenAPI JSON |
| --- | --- | --- |
| measurement-service | <http://localhost:8081/swagger-ui.html> | `/v3/api-docs` |
| forecast-service | <http://localhost:8082/swagger-ui.html> | `/v3/api-docs` |
| alert-service | <http://localhost:8083/swagger-ui.html> | `/v3/api-docs` |
| ai-inference | <http://localhost:8000/docs> | `/openapi.json` |

Behind the Docker gateway the same paths are available under
`http://localhost:8080/measurement/…`, `/forecast/…`, `/alert/…`.

---

## 1. Conventions

* **Auth** — HTTP Basic on every `/api/**` endpoint. `viewer` reads, `operator`
  (`ROLE_OPERATOR`) writes. Health and documentation endpoints are public.
* **Pagination** — `page` (0-based), `size` (≤ 200), `sort=field,asc|desc`.
  Responses use one envelope:
  ```json
  {"content": [], "page": 0, "size": 20, "totalElements": 0, "totalPages": 0,
   "first": true, "last": true, "sort": "createdAt,desc"}
  ```
* **Instants** — ISO-8601 UTC (`2021-04-01T23:00:00Z`).
* **Errors** — identical body everywhere:
  ```json
  {"timestamp": "2026-04-01T10:00:00Z", "status": 409, "code": "INCOMPATIBLE_MODEL",
   "message": "Model … was trained on …", "path": "/api/predictions",
   "details": {"modelDataset": "usgs", "seriesDataset": "instructor"},
   "violations": [{"field": "frequency", "message": "…"}]}
  ```
* **Status codes** — `200` read, `201` created, `400` malformed request, `401`
  unauthenticated, `403` wrong role, `404` unknown resource, `409` business
  rule (model/dataset/window/threshold), `422` validation (including invalid
  import files), `502` upstream rejected the call, `503` upstream unavailable.

---

## 2. measurement-service (`:8081`)

### `POST /api/data/import` — CSV/JSON multipart import *(OPERATOR)*

`multipart/form-data`:

| Field | Required | Notes |
| --- | --- | --- |
| `file` | yes | CSV (with header) or JSON, UTF-8 |
| `datasetName` | yes | ≤ 120 chars, unique per dataset |
| `datasetKind` | yes | `WATER_CONSUMPTION` \| `RIVER_DISCHARGE` \| `METEOROLOGICAL_PROXY` |
| `targetVariable` | yes | column the models predict (`Consumption`, `Discharge`, …) |
| `unit` | yes | `m³/h`, `ft³/s`, `°C`, … |
| `frequency` | yes | `PT15M` \| `PT30M` \| `PT1H` \| `PT6H` \| `P1D` |
| `source` | no | provider URL / DOI |
| `datasetDescription` | no | free text |
| `startTime`, `endTime` | no | keep only observations inside the range |
| `allowDstGap` | no | default `true`: accept the missing spring-forward hour |
| `skipInvalidRows` | no | default `false`: empty values reject the file; `true` counts them as skipped (gaps are reported, never interpolated) |

```bash
curl -u operator:OPERATOR_PASSWORD -X POST http://localhost:8081/api/data/import \
  -F "file=@data/raw/usgs_potomac_discharge.csv" \
  -F datasetName="USGS Potomac 01646500" \
  -F datasetKind=RIVER_DISCHARGE \
  -F targetVariable=Discharge \
  -F unit=ft3/s -F frequency=P1D -F source="USGS NWIS"
```

`201`:

```json
{"importJobId": "1f6c…", "datasetId": "0b3a…", "datasetName": "USGS Potomac 01646500",
 "datasetKind": "RIVER_DISCHARGE", "format": "CSV", "targetVariable": "Discharge",
 "unit": "ft3/s", "frequency": "P1D", "totalRows": 3652, "insertedRows": 3652,
 "skippedRows": 0, "startAt": "2010-01-01T00:00:00Z", "endAt": "2019-12-31T00:00:00Z",
 "series": [{"variable": "Discharge", "unit": "ft3/s", "target": true, "observationCount": 3652}],
 "skipped": []}
```

Errors: `422 VALIDATION_ERROR` (missing column, bad timestamp, missing value —
with `violations[].line`), `409 FREQUENCY_MISMATCH` (grid break),
`409 DATA_INTEGRITY_VIOLATION` (duplicate instant already stored),
`409 DATASET_KIND_CONFLICT` (existing dataset with another physical kind).

### `POST /api/data/import/json` *(OPERATOR)*

Same contract, JSON body:

```json
{"request": {"datasetName":"…","datasetKind":"RIVER_DISCHARGE","targetVariable":"Discharge",
             "unit":"ft3/s","frequency":"P1D","source":"…"},
 "fileName": "discharge.json",
 "content": {"rows": [{"timestamp":"2010-01-01T00:00:00Z","Discharge":6050.0}]}}
```

### `GET /api/datasets`

List of datasets with their series (ids, names, kinds, coverage).

### `GET /api/series`

Query: `search` (name/variable substring), `kind`, `dataset`, `onlyTargets`,
`page`, `size`, `sort`. Paginated `SeriesResponse`:

```json
{"id": "…", "datasetId": "…", "datasetName": "Hourly Water Demand … (KIT / Siemens AG)",
 "datasetKind": "WATER_CONSUMPTION", "datasetKindLabel": "real water consumption",
 "proxy": false, "waterConsumption": true, "variable": "Consumption", "unit": "m3/h",
 "frequency": "PT1H", "target": true, "observationCount": 46026,
 "startAt": "2016-01-01T00:00:00Z", "endAt": "2021-04-01T23:00:00Z",
 "valueMin": 1.0, "valueMax": 5799.0, "valueMean": 2255.9, "valueStddev": 1016.2,
 "skippedRows": 0}
```

### `GET /api/series/{id}`
Single series (same shape).

### `GET /api/series/{id}/observations`
Query: `from`, `to`, `page`, `size`, `sort`. Returns rows
`{"id": 123, "timestamp": "…", "value": 2100.5, "features": {…}}` plus series
metadata (see `ObservationWindowResponse`).

### `GET /api/series/{id}/window`
Query: `size` (default 48), `before` (exclusive), `from`, `sort=asc`.
The **only** endpoint forecast-service uses to build a model input: it returns
the rows **in the dataset feature order** (`featureOrder`) so the contract is
explicit.

### `GET /api/observations/{id}` — single observation by identifier
### `GET /api/series/{id}/observations/{observationId}` — same, series-scoped

### `GET /api/series/{id}/statistics`
Query: `from`, `to`, `latest` (default 12). Returns count, min/max/mean/stddev,
coverage, gaps and the latest observations — used by the dashboard cards.

### `GET /api/series/{id}/range`
Query: `from`, `to` (required). Flat list `[{observedAt, value}]`, used by the
forecast comparison and by the alert evaluator.

---

## 3. forecast-service (`:8082`)

### `POST /api/predictions` *(OPERATOR)*

```json
{"seriesId": "…", "model": "TCN", "modelId": "tcn-instructor-seq48-v1",
 "sequenceLength": 48, "horizon": 1, "inputSource": "SERIES"}
```

| Field | Required | Notes |
| --- | --- | --- |
| `seriesId` | yes | must exist in measurement-service |
| `model` | yes | `LSTM` \| `TCN` (others → `409 MODEL_NOT_DEPLOYABLE`) |
| `modelId` | no | explicit version; must match model + dataset + sequence length |
| `sequenceLength` | no | `24` \| `48` \| `72` (default 48) |
| `horizon` | no | must be `1` (`409 UNSUPPORTED_HORIZON` otherwise) |
| `inputSource` | no | `SERIES` (default) \| `EXPLICIT` \| `REFERENCE_SNAPSHOT` \| `REFERENCE_LIVE` |
| `history` | for `EXPLICIT` | exactly `sequenceLength` rows: `{"timestamp": "…", "values": [...]}` |
| `beforeTimestamp` | for `REFERENCE_*` | optional end of the reference window |

`201 PredictionResponse`:

```json
{"id": "…", "seriesId": "…", "datasetKey": "instructor", "datasetKind": "WATER_CONSUMPTION",
 "modelName": "TCN", "modelVersion": "1.0.0", "modelKey": "tcn-instructor-seq48-v1",
 "sequenceLength": 48, "horizon": 1, "status": "COMPLETED", "target": "Consumption",
 "unit": "m3/h", "historyStartAt": "2021-03-31T00:00:00Z", "historyEndAt": "2021-04-01T23:00:00Z",
 "forecastStartAt": "2021-04-02T00:00:00Z", "forecastEndAt": "2021-04-02T00:00:00Z",
 "inputSource": "SERIES", "inferenceLatencyMs": 3.2, "totalLatencyMs": 41.7,
 "createdAt": "…", "values": [{"step": 1, "forecastAt": "2021-04-02T00:00:00Z",
 "value": 2410.51, "actualValue": null}]}
```

Business failures (see `docs/ARCHITECTURE.md` §5.2 for the table):
`INSUFFICIENT_HISTORY`, `FREQUENCY_MISMATCH`, `MISSING_FEATURE_VALUE`,
`FEATURE_MISMATCH`, `TARGET_MISMATCH`, `UNIT_MISMATCH`, `INCOMPATIBLE_MODEL`,
`UNKNOWN_DATASET` (409); `INFERENCE_UNAVAILABLE` (503);
`INFERENCE_REJECTED` (502); `REFERENCE_WINDOW_REJECTED` (409).

### `GET /api/predictions/{id}` — archived prediction
### `GET /api/predictions?seriesId&status&model&dataset&from&to&page&size&sort` — history
### `GET /api/series/{seriesId}/predictions` — history of one series

### `GET /api/predictions/{id}/comparison`

```json
{"predictionId": "…", "modelName": "TCN", "modelVersion": "1.0.0",
 "target": "Consumption", "unit": "m3/h", "comparedCount": 1, "missingCount": 0,
 "mae": 12.4, "rmse": 12.4, "mape": 0.51,
 "points": [{"step": 1, "forecastAt": "…", "predicted": 2410.51, "actual": 2398.11, "error": 12.40}]}
```

`missingCount > 0` means the actual observation does not exist yet (the future
is not invented); metrics are computed only on real pairs and are `null` when
nothing can be compared.

### `GET /api/models`, `GET /api/models/{id}` — registry mirror
### `POST /api/models/sync` *(OPERATOR)* — re-import from ai-inference

### `GET /api/reference/{dataset}` — reference timeline metadata (passthrough)
### `GET /api/health` — aggregated dependency health

---

## 4. alert-service (`:8083`)

### `POST /api/alerts/rules` *(OPERATOR)*

```json
{"seriesId": "…", "seriesLabel": "KIT consumption", "datasetKind": "WATER_CONSUMPTION",
 "metric": "VALUE", "eventSource": "FORECAST",
 "upperWarning": 3000, "upperCritical": 3600,
 "lowerWarning": 800, "lowerCritical": 500,
 "severity": "WARNING", "sustainedPoints": 1, "unit": "m3/h",
 "evaluationIntervalMinutes": 1440,
 "notifyConsole": true, "notifyWebhook": "https://hooks.example/…", "notifyEmail": null,
 "enabled": true}
```

* at least one threshold is mandatory (`422` otherwise);
* `upperWarning < upperCritical` and `lowerCritical < lowerWarning` are checked
  in the request **and** by a database `CHECK`;
* `(seriesId, metric, eventSource)` is unique — one rule per kind of check,
  editing uses `PUT`.

### `GET /api/alerts/rules?datasetKind=` — list
### `PUT /api/alerts/rules/{id}` *(OPERATOR)* — full update
### `PATCH /api/alerts/rules/{id}/enabled` *(OPERATOR)* — `{"enabled": false}`

### `GET /api/alerts/summary` — dashboard counters + latest alerts
### `GET /api/alerts?seriesId&status&severity&source&from&to&page&size&sort` — history
### `GET /api/alerts/{id}` — one alert (values, threshold, lifecycle)
### `PATCH /api/alerts/{id}/acknowledge` *(OPERATOR)* — sets `ACKNOWLEDGED`,
  records the account, suppresses the same event for `ALERT_DEDUP_SUPPRESS_HOURS`
### `GET /api/alerts/{id}/notifications` — delivery attempts

### Internal evaluation endpoints (called by forecast-service)

| Method | Path | Purpose |
| --- | --- | --- |
| POST | `/api/evaluations/forecast/{predictionId}` | evaluate forecast rules for a stored prediction (idempotent) |
| POST | `/api/evaluations/series/{seriesId}` | evaluate measurement rules for one series now |
| POST | `/api/evaluations` | evaluate every enabled rule |
| POST | `/api/evaluations/poll` | one scheduler sweep (also runs automatically) |

---

## 5. ai-inference (`:8000`)

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/health` | `{status, registry_version, models_available, torch_used, artifact_dir}` |
| GET | `/models` | compact catalogue |
| GET | `/models/{id}` | full entry: feature order, units, scaler, metrics, hashes |
| GET | `/datasets` | dataset descriptors (proxy flag, units, timing) |
| GET | `/reference/{dataset}` | snapshot coverage and live policy |
| POST | `/predict` | one-step-ahead prediction |

`POST /predict` (explicit window):

```json
{"model_id": "lstm-usgs-seq48-v1",
 "timestamps": ["2019-12-29T00:00:00Z", "…"],
 "values": [[6050.0, 3.1, 0.0, 1.0], "…"]}
```

`POST /predict` (reference window):

```json
{"model_id": "lstm-usgs-seq48-v1", "use_reference_history": true, "reference_source": "snapshot"}
```

See `docs/MODEL_INTEGRATION.md` §6 for the response and error contract.

---

## 6. Frontend gateway mapping

| Browser request | Rewritten to |
| --- | --- |
| `/measurement/api/series` | `measurement-service:8081/api/series` |
| `/forecast/api/predictions` | `forecast-service:8082/api/predictions` |
| `/alert/api/alerts` | `alert-service:8083/api/alerts` |

The dashboard never needs absolute service URLs, and ai-inference is never
reachable from the browser (its metadata is exposed through
`/forecast/api/reference/{dataset}`).
