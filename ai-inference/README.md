# AquaSmart AI Inference microservice

FastAPI service that serves the LSTM/TCN one-step forecasters trained by the
AquaSmart research pipeline (`src/`) using a **pure-numpy** runtime.

The service does **not** retrain, refit or reimplement anything: model weights,
architecture parameters, scaler statistics and metrics are produced by the
research pipeline and copied into a registry at build time. Every value the API
returns comes from `artifacts/registry.json`.

---

## Quick start

```powershell
cd services\ai-inference

# 1. one-time: build the model registry + lossless numpy artifacts
python scripts\build_registry.py              # add --refit-scalers to re-derive the scaler
# 2. one-time: build the deployment reference series (needs data/raw)
python -m aquasmart_inference.build_reference
# 3. verify numerics (numpy vs torch vs stored predictions)
python scripts\verify_equivalence.py
# 4. run
python -m uvicorn aquasmart_inference.main:app --port 8001
# 5. tests / smoke
python -m pytest tests -q
python scripts\smoke_test.py
```

Docker (build context = this directory):

```bash
docker build -t aquasmart/ai-inference -f ai-inference/Dockerfile .   # from the project root
docker run --rm -p 8000:8000 aquasmart/ai-inference
```

---

## Endpoints

| Method | Path | Description |
|---|---|---|
| GET | `/health` | `status` (`ok`/`degraded`), `models_loaded`, `models_available`, `datasets`, `version`, `timestamp`, `uptime_seconds`, `torch_used: false` |
| GET | `/models` | Compact list of servable models (id, name, dataset, sequence_length, forecast_horizon, target, target_unit, version, metrics, servable) |
| GET | `/models/{name_or_id}` | Full registry entry. Accepts the id (`tcn-instructor-seq48-v1`) or a name with `?dataset=&sequence_length=`; an ambiguous name returns **400** with `details.candidates` |
| GET | `/datasets` | Dataset descriptors, event flags, reference availability and timeline |
| GET | `/reference/{dataset}` | Reference metadata for the frontend "system health" page: `rows`, `start`, `end`, `feature_order`, `units`, `is_proxy`, `is_water_consumption`, `live_source` (availability + endpoint + parameters) and `live_cache` (age vs TTL) |
| POST | `/predict` | One-step-ahead forecast (explicit history **or** reference history) |
| GET | `/docs`, `/redoc`, `/openapi.json` | Auto-generated OpenAPI documentation |

### Error contract

Every expected failure returns the same body:

```json
{"timestamp": "...", "status": 422, "error": "Unprocessable Entity",
 "code": "invalid_input", "message": "Expected exactly 48 history rows for this model, got 24.",
 "details": {"expected_rows": 48, "received_rows": 24}}
```

`code` values: `model_not_found` (404), `ambiguous_model` (400),
`dataset_mismatch` (400), `invalid_input` / `request_validation_error` (422),
`live_source_unavailable` (422, `reference_source: "live"` on Jena/KIT),
`reference_unavailable` (404), `online_data_disabled` (503),
`online_data_failed` (502), `registry_not_found` (503), `artifact_corrupted` (500).

### `POST /predict`

**A. Explicit history** (rows with named features; order of keys is irrelevant):

```json
{
  "model_id": "tcn-jena-seq48-v1",
  "history": [
    {"timestamp": "2011-04-14T08:00:00", "features": {"T (degC)": 4.91, "Tdew (degC)": -0.54,
      "rh (%)": 67.68, "VPmax (mbar)": 8.68, "VPact (mbar)": 5.87, "sh (g/kg)": 3.69, "p (mbar)": 991.31}},
    "... 47 more rows ending at the last known instant ..."
  ]
}
```

**B. Explicit history as parallel arrays** (order = registry `feature_names`;
send `features: [...]` to have the order checked):

```json
{"model_id": "lstm-usgs-seq48-v1", "timestamps": ["2019-12-20T00:00:00", "..."],
 "values": [[6000.0, 4.2, 380.0], "..."]}
```

**C. Reference history** (used by the Java forecast-service):

```json
{"model_id": "tcn-instructor-seq48-v1", "use_reference_history": true}
{"model_id": "lstm-usgs-seq72-v1", "use_reference_history": true,
 "before_timestamp": "2017-06-15T00:00:00Z", "reference_source": "live"}
```

* Without `before_timestamp` the last `sequence_length` reference rows are used.
  The **prediction continues from the end of the snapshot**, never from "now".
* `before_timestamp` selects the last rows strictly before that instant.
* `reference_source: "snapshot"` (default) uses the bundled reference series.
* `reference_source: "live"` (**USGS only**) extends the snapshot with live NWIS
  daily values:

  ```
  GET https://waterservices.usgs.gov/nwis/dv/?format=rdb&sites=01646500
      &startDT=<day after the last snapshot row>&endDT=<today>
      &parameterCd=00060,00010,00095&siteStatus=all
  ```

  parsed with `src/data/usgs.py::parse_rdb` + `_to_value_frame` (daily mean
  `00003` preferred), merged with the snapshot using the training-time rule
  (`ffill` + `dropna`). The merged series is cached to
  `cache/usgs_live.parquet` (+ `cache/usgs_live.meta.json`) and reused for
  `AQUASMART_LIVE_CACHE_TTL_MINUTES` (default **720**). A live call costs one
  upstream HTTP request, so it is **not** intended for per-user-request use.
* Jena and the KIT dataset have **no live source**: `reference_source: "live"`
  returns **422** with `code: "live_source_unavailable"` (snapshot only).
* **Network failures never fail the request.** The service falls back to the
  cached live series (even if stale) or the bare snapshot and reports
  `history_source: "fallback"` + `live_warning`. Disabling online data
  (`AQUASMART_ALLOW_ONLINE_DATA=false`) behaves the same way.

**Response** (all modes; the provenance fields are additive):

```json
{"model_id": "lstm-usgs-seq48-v1", "name": "LSTM", "dataset": "usgs",
 "dataset_kind": "hydrological observation", "is_proxy": false, "is_water_consumption": false,
 "target": "Discharge (ft3/s)", "target_unit": "ft3/s",
 "forecast_horizon": 1, "sequence_length": 48,
 "prediction": [9934.907], "prediction_timestamps": ["2026-12-03T00:00:00+00:00"],
 "history_source": "live",                                   // snapshot | live | fallback
 "history_first_timestamp": "2026-10-16T00:00:00+00:00",
 "history_last_timestamp": "2026-12-02T00:00:00+00:00",
 "forecast_timestamp": "2026-12-03T00:00:00+00:00",
 "live_rows_added": 2528,                                    // 0 for snapshot
 "live_cache_age_minutes": 0.0,                              // null for snapshot
 "upstream_latency_ms": 28934.1,                             // live lookup time (0 for snapshot/explicit)
 "latency_ms": 5.34, "model_version": "1.0.0",
 "scaler_source": "training-run (standard, data d83eb94374eb)",
 "input_checks": {"rows": 48, "feature_order_verified": true, "live_lookup_ms": 28934.1, "...": "..."},
 "history_used": {"source": "live", "count": 48,
                  "first_timestamp": "2026-10-16T00:00:00+00:00",
                  "last_timestamp": "2026-12-02T00:00:00+00:00",
                  "live_rows_added": 2528, "live_cache_age_minutes": 0.0,
                  "live_cache_hit": false, "live_fetched_at": "2026-12-04T01:12:09+00:00",
                  "live_request_url": "https://waterservices.usgs.gov/nwis/dv/?...",
                  "snapshot_end": "2019-12-31T00:00:00"}}
```

`live_warning` is present only on fallback (e.g. `"live USGS fetch failed (...);
using the cached live series"`). `realtime_hint` appears when the history ends
before the snapshot end (the forecast is *not* "now").

#### Input validation (strict, no silent imputation)

* exactly `sequence_length` rows;
* feature names **and order** must equal the registry contract (permutations are
  rejected with `same_set_different_order: true` for explicit `features`);
* no NaN/Inf (values are never imputed);
* timestamps strict-increasing, no duplicates, spacing exactly equal to the
  dataset step (hourly: 1 h, USGS: 1 day). A daylight-saving spring-forward
  hour (wall clock 02:00 missing) is **rejected** — use UTC on a continuous
  axis or the reference history;
* `dataset` (optional) must match the model's dataset;
* unknown `model_id` → 404.

---

## Registry

`artifacts/registry.json` (generated by `scripts/build_registry.py`) contains
18 entries — `{lstm, tcn} × {jena, usgs, instructor} × {24, 48, 72}` — each with:
id, name, dataset metadata (`kind`, `is_proxy`, `is_water_consumption`),
architecture description, `params`, `sequence_length`, `forecast_horizon`,
`feature_names` (exact order) + units, `target`/`target_unit`,
`frequency`/`step_minutes`, `scaler` {kind, mean[], scale[], source,
data_sha256, train_rows}, `checkpoint_path`/`checkpoint_sha256`,
`artifact`/`artifact_sha256`, `version`, `metrics` {mae, rmse, r2} (copied from
`results/**/results_seq{N}.json`), `trained_at`, `trained_with`, `servable`,
and `reference_timeline` {start, end, rows}.

`artifacts/models/{id}.npz` stores the `state_dict` **losslessly** (one
numpy array per key, original dtype, `allow_pickle=False`, plus a format
version and build metadata). The build asserts byte-equality after re-reading
every artifact, then `scripts/verify_equivalence.py` rebuilds each network with
the **original classes from `src/models`** and compares 35 windows per model
(32 random + first/middle/last of a real test slice) against (a) torch-loading
the `.pt` checkpoint and (b) the stored prediction CSVs. The report lives in
`artifacts/equivalence_report.json`.

`--refit-scalers` recomputes the StandardScaler mean/scale from the train
partition (first 70 % of the series the pipeline prepared; for Jena, the
train+val head of the hourly series) and **fails** if the max relative
difference to the recorded values exceeds `1e-6`.

`artifacts/train_stats.json` records the train-partition row count, mean,
scale and value digest per dataset.

### Reference data

`reference/{jena,usgs,instructor}.parquet` + `.meta.json` contain the
native-resolution series exactly as the research pipeline saw them:

| dataset | rows | span | step | notes |
|---|---|---|---|---|
| `usgs` | 3 652 | 2010-01-01 → 2019-12-31 | 1 day | `ffill().dropna()`; drivers stop being reported after 2019-09-30 |
| `instructor` | 46 026 | 2016-01-01 → 2021-04-01 23:00 | 1 h | KIT DST duplicate hours averaged; six missing spring-forward hours are kept missing (never fabricated) |
| `jena` | 70 129 | 2009-01-01 → 2017-01-01 | 1 h | hourly means of the 10-minute archive |

The meta JSONs record the source file/hash, cleaning steps and a digest of the
values. `tests/test_reference_integration.py` asserts the reference equals
`load_dataset(cfg, ...)` value-by-value.

#### Importing the series into measurement-service

The demo imports the three datasets through the dashboard's `/import` page.
`scripts/export_reference_csv.py` renders the shipped reference parquet as
import-ready CSVs (UTC `%Y-%m-%dT%H:%M:%SZ` timestamps, original feature column
order, six decimals) and prints the matching `datasetKind` / `targetVariable` /
`unit` for each file:

```powershell
python -m scripts.export_reference_csv --all --out .\exports   # or --dataset usgs
```

It writes `instructor_export.csv` (`WATER_CONSUMPTION`, target `Consumption`,
`m3/h`), `usgs_export.csv` (`RIVER_DISCHARGE`, target `Discharge (ft3/s)`,
`ft3/s`) and `jena_export.csv` (`METEOROLOGICAL_PROXY`, target `T (degC)`,
`degC`), and exits non-zero with a clear message when a dataset was never built.
Nothing is recomputed — the CSVs are a faithful rendering of `reference/*.parquet`.

---

## Environment variables

| Variable | Default | Meaning |
|---|---|---|
| `AQUASMART_PROJECT_ROOT` | sibling `../AquaSmart_DL` | location of the research code `src/` (build tools, verification, live-parser reuse) |
| `AQUASMART_ARTIFACT_DIR` | `ai-inference/artifacts` | registry, models, reports, live cache |
| `AQUASMART_REGISTRY_PATH` | `<artifact dir>/registry.json` | registry override |
| `AQUASMART_REFERENCE_DIR` | `ai-inference/reference` | reference parquet directory |
| `AQUASMART_LIVE_CACHE_DIR` | `ai-inference/cache` | live USGS cache (`usgs_live.parquet` + `.meta.json`) |
| `AQUASMART_ALLOW_ONLINE_DATA` | `true` | allow the USGS live fetch / Jena download; `false` serves `live` requests as `fallback` with a warning |
| `AQUASMART_REQUEST_TIMEOUT_S` | `120` | expected request budget (logged on overrun, `X-Process-Time-Ms` header always set); a cold live call waits for one upstream fetch |
| `AQUASMART_LIVE_TIMEOUT_S` | `20` | timeout of one USGS NWIS request (read timeouts are not retried) |
| `AQUASMART_LIVE_CACHE_TTL_MINUTES` | `720` | live cache TTL (12 h); inside the TTL no upstream call is made |
| `AQUASMART_TORCH_THREADS` | `1` | BLAS threads; 1 is fastest for the small matrices here |

---

## Architecture decisions and trade-offs

* **numpy runtime instead of torch in the container.** The CPU torch wheel is
  ~100–200 MB; the artifacts are < 1.5 MB and a window needs only a few
  thousand multiply-adds. The numpy forward passes (LSTM with the PyTorch gate
  order `i, f, g, o`; causal dilated TCN with `weight_norm` folded as
  `w = g·v/‖v‖₂` over the kernel dims) reproduce torch to ≤ 5e-7 and the
  stored prediction CSVs to ≤ 0.007 ft³/s (≈ 5e-7 relative). torch is needed
  only by the offline build/verification scripts.
* **Lossless `.npz` artifacts** instead of pickled/binary-serialised torch
  states: no pickle (`allow_pickle=False`), no torch version coupling,
  byte-identical to the checkpoint tensors (asserted at build time).
* **float64 internally** for dtype/BLAS-independent reproducibility, then
  float32 for the network input exactly like `TimeSeriesScaler.transform`.
* **Registry as the single source of truth**: the API never hardcodes paths,
  scalers, versions or dataset lists; `/predict` cannot mix a KIT model with
  Jena features because both come from the same entry.
* **Strict interval checks**: density-only checks (count + total span) would
  let a DST spring-forward hour pass; the service validates every spacing.
* **Reference memoisation** keyed by path/mtime/size: a prediction no longer
  pays a 15–400 ms parquet read per request while a rebuilt file is still
  picked up.

---

## Limitations

* **One-step horizon only.** The models forecast the next observation. Multi-step
  recursion (feeding predictions back as inputs, including exogenous drivers) is
  possible but has **not** been validated and is deliberately not offered.
* **Snapshot data, not "now".** Predictions from `use_reference_history` continue
  from the snapshot end — USGS **2019-12-31** (or the latest live day when
  `reference_source: "live"` succeeds), KIT **2021-04-01 23:00**, Jena
  **2017-01-01**. The response reports the actual last timestamp used.
* **No live data for Jena or KIT.** Only USGS has a public feed; `live` on those
  datasets is rejected with a 422 (`live_source_unavailable`).
* **USGS live data are provisional** and may be revised; the live cache TTL is
  12 h by default and a failed fetch degrades to the cached/snapshot series.
* **Live latency is upstream, not model latency.** One NWIS round trip can take
  10–40 s on slower links (measured ~29 s from the development machine); the
  model itself adds ~5 ms. `upstream_latency_ms` reports it, the cache (TTL)
  keeps repeated calls free, and `AQUASMART_LIVE_TIMEOUT_S` bounds one attempt.
  A Java forecast-service should call live predict on a schedule or in the
  background, not synchronously for every user request.
* **Physical meaning differs per dataset** (meteorological proxy / hydrological
  observation / real water consumption). Models are never mixed across
  datasets and the dataset flags are surfaced in every response.
* **Metrics** are the research pipeline's test-set values, computed on the
  research split; they are metadata, not a guarantee for arbitrary inputs.

---

## Layout

```
ai-inference/
├── aquasmart_inference/
│   ├── config.py            env-driven settings
│   ├── features.py          dataset descriptors + feature contracts
│   ├── registry.py          registry build / lookup
│   ├── model_runtime.py     numpy LSTM/TCN forward passes, npz I/O
│   ├── preprocessing.py     validation + scaling
│   ├── service.py           prediction orchestration
│   ├── reference_data.py    reference builder (CLI: build_reference)
│   ├── live_data.py         USGS NWIS live extension
│   ├── errors.py            error taxonomy (JSON contract)
│   ├── paths.py             optional import of the research `src/` package
│   └── main.py              FastAPI app
├── scripts/                 build_registry.py, verify_equivalence.py, smoke_test.py
├── tests/                   pytest suite (TestClient + numerical + integration)
├── artifacts/               registry.json, models/*.npz, reports, train_stats
├── cache/                   live USGS merged series (created on first live call)
├── reference/               *.parquet + *.meta.json
├── data/                    10-minute Jena snapshot used to rebuild the reference
├── Dockerfile, requirements*.txt, pytest.ini, README.md
```
