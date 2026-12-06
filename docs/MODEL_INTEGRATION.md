# AquaSmart — Model Integration (AI inference)

**Goal:** serve the *already trained* LSTM and TCN checkpoints through a FastAPI
service, using **exactly** the preprocessing of the research pipeline, and be
able to prove it.

---

## 0. Two projects, one artifact contract

| Project | Role |
| --- | --- |
| `../AquaSmart_DL` | **Authoritative.** Datasets, training, checkpoints (`results/**/checkpoints/*.pt`), metrics, notebooks, reports. Its `docs/MODEL_ARTIFACTS.md` lists every file the application consumes. |
| this project | **Consumer + runtime copy.** `ai-inference/` holds a self-contained copy of what inference needs; no service imports research code. |

The only link is `ai-inference/scripts/sync_artifacts.py`:

| Command | Needs `AquaSmart_DL` | Effect |
| --- | --- | --- |
| `verify` | no | re-hash the runtime copy against `artifacts_manifest.json` (CI, Docker image, tests) |
| `check` | yes | `verify` + re-hash the research sources (checkpoints, raw data, reference provenance) |
| `export --build` | yes (+ torch) | regenerate `artifacts/registry.json`, `artifacts/models/*.npz` and `reference/` from the research project, then write the manifest |

`artifacts_manifest.json` records, for every runtime file, its SHA-256, and for every research file it descends from, its SHA-256 as well — so "is my runtime copy still the one built from these checkpoints?" is a one-line answer.

---

## 1. Provenance chain

```
AquaSmart_DL/config/config.yaml              training run (scripts/**, unchanged)
        │
        ├── dataset split (70/15/15 chronological, never shuffled)
        ├── StandardScaler fit on the TRAIN split only
        └── model checkpoint
                  results/multidataset/<dataset>/checkpoints/{lstm,tcn}_seq{N}.pt
                        │            (18 checkpoints — untouched, no retraining)
                        ▼
        ai-inference/scripts/sync_artifacts.py export --build   (export step)
                        │  • loads the checkpoint with torch
                        │  • re-reads the training scaler statistics
                        │  • reads results/**/metrics.json (no recomputation)
                        │  • writes a dependency-free numpy artifact
                        ▼
        ai-inference/artifacts/                    (runtime copy, checksummed)
            registry.json                 18 entries + dataset descriptors
            models/<id>.npz               weights + scaler mean/scale
            equivalence_report.json       numerical proof against torch
                        │
                        ▼
        ai-inference (FastAPI, numpy forward pass)  →  forecast-service
```

Nothing in this chain modifies `config/`, `results/`, `data/` or the
notebooks. The export is additive and idempotent.

---

## 2. Model registry entry (one per model version)

`ai-inference` publishes the registry on `GET /models` (compact) and
`GET /models/{id}` (full). `forecast-service` mirrors it into
`forecast.model_versions`. Fields and their origin:

| Field | Example | Origin |
| --- | --- | --- |
| `id` / `model_key` | `tcn-instructor-seq48-v1` | `<architecture>-<dataset>-seq<length>-v<version>` |
| `name` | `TCN` | config |
| `dataset` | `instructor` (KIT/Siemens) | config |
| `dataset_name` | `Hourly Water Demand of a Mixed District (KIT / Siemens AG)` | config |
| `dataset_kind` | `water consumption (real supply network)` | config + audit |
| `is_proxy` | `false` (Jena entries: `true`) | `docs/FINAL_AUDIT.md` |
| `architecture` | `TCN dilated causal, …` | config |
| `params` | hidden size, layers, dropout, learning rate | config |
| `sequence_length` | 24 \| 48 \| 72 | config |
| `forecast_horizon` | **1** | config (one-step regressors) |
| `feature_names` | `["Consumption","Temperature","Rain","Sun"]` | **training order** — the inference contract |
| `feature_units` | `{Consumption: "m3/h", Temperature: "degC", …}` | config |
| `target`, `target_unit` | `Consumption`, `m3/h` | config |
| `frequency`, `step_minutes` | `1h`, `60` | config |
| `scaler` | `{kind: "standard", mean: […], scale: […], source: "training-run", data_sha256, train_rows}` | **training scaler** |
| `checkpoint_path`, `checkpoint_sha256` | `results/.../lstm_seq24.pt`, `7b61d2dc…` | file system |
| `artifact`, `artifact_sha256` | `models/lstm-instructor-seq24-v1.npz`, `66b55bb7…` | export step |
| `version` | `1.0.0` | registry |
| `metrics` | `{mae, rmse, r2}` | `results/**/metrics.json` (copied, never recomputed) |
| `trained_at` | ISO instant | checkpoint / results metadata |

The 18 servable entries:

| Dataset | LSTM | TCN | Sequence lengths |
| --- | --- | --- | --- |
| `instructor` (KIT/Siemens, m³/h) | 3 | 3 | 24, 48, 72 |
| `usgs` (Potomac discharge, ft³/s) | 3 | 3 | 24, 48, 72 |
| `jena` (meteorological proxy, °C) | 3 | 3 | 24, 48, 72 |

`Persistence` (naive/seasonal baseline) and `Random Forest` remain in the
research comparisons only. They have **no** entry in the registry, the AI API
returns `404 MODEL_NOT_FOUND` for them, and `forecast-service` refuses them
up-front with `409 MODEL_NOT_DEPLOYABLE`. They are never presented as
deployable.

---

## 3. Export process

```bash
cd ai-inference
python -m scripts.sync_artifacts export --research-root ../AquaSmart_DL --build  # regenerate + checksums
python -m scripts.sync_artifacts check  --research-root ../AquaSmart_DL         # runtime + sources
python -m scripts.verify_equivalence                                                     # torch vs numpy proof
```

`build_registry.py`:

1. discovers the checkpoints and the matching training configuration for each
   (dataset, architecture, sequence length) triple;
2. reads the training split statistics (`StandardScaler`: `mean_`, `scale_`)
   from the run artifacts — the values are copied, not re-fitted;
3. converts the state dict to plain numpy arrays and stores them with the
   scaler vectors in `<id>.npz` (lossless, no pickle, no torch at runtime);
4. copies `metrics.json` verbatim into the entry;
5. records both SHA-256 hashes (checkpoint and artifact) so the chain is
   auditable;
6. writes `registry.json` (`registry_version: 1`, `generated_at`, dataset
   descriptors, training statistics, skipped entries).

The serving process **never imports torch** (`/health` reports
`torch_used: false`) and **never trains**: a request only performs
`standardise → forward pass → inverse-transform`.

---

## 4. Preprocessing contract (identical to training)

For a window of `L` rows (oldest first), with features in `feature_names` order:

```
z[i, f] = (x[i, f] - mean[f]) / scale[f]          for i in 0..L-1, f in features
prediction_z = model(z)                            # last timestep → 1 value
prediction   = prediction_z * scale[target] + mean[target]
```

Guarantees enforced by code and tests:

* **feature order** — the caller must send feature vectors in the registry
  order; a wrong width or order is rejected with `422 INVALID_SHAPE`, and
  `forecast-service` independently cross-checks the series feature order
  against the model (`FEATURE_MISMATCH`).
* **sequence length** — must equal the model's `sequence_length`
  (24/48/72), otherwise `422 INVALID_SHAPE`.
* **per-dataset scaler** — the scaler travels with the artifact. The Jena
  scaler can never be applied to KIT or USGS because the artifact of a KIT
  model contains only KIT statistics.
* **units** — the response echoes `target` and `target_unit`; the caller
  compares them with the series metadata (`UNIT_MISMATCH`, `TARGET_MISMATCH`).
* **no imputation** — a window with a missing value or an irregular step is
  refused before reaching the network.

---

## 5. Numerical equivalence (verified, not asserted)

`artifacts/equivalence_report.json` — regenerated by `scripts/verify_equivalence.py`:

| Check | Tolerance | Result |
| --- | --- | --- |
| network output, torch vs numpy, same scaled input | `< 1e-4` absolute | **max 1.4e-7** |
| artifact vs checkpoint state dict | lossless (`np.allclose`) | **18/18 lossless** |
| prediction vs the stored research predictions (`results/**/predictions_*.csv`) | `0.01 × max(1, target_std)` | **within tolerance on every model** |
| backward compatibility with the stored test-split predictions (LSTM/TCN × 3 datasets × 3 lengths) | — | **18/18 passed** |

Summary from the report:

```json
{"tolerances": {"network_abs": 0.0001, "stored_predictions": "0.01 x max(1, target std)"},
 "summary": {"models": 18, "passed": 18, "failed": 0}, "passed": true}
```

Example (KIT LSTM, seq 24):

```json
{"id": "lstm-instructor-seq24-v1",
 "windows": 35,
 "lossless_npz": true,
 "max_abs_diff_network": 1.44e-7,
 "max_abs_diff_target": "0.000147 m3/h",
 "max_abs_diff_stored_csv": "0.000392 m3/h",
 "stored_csv": "results/multidataset/instructor/predictions/predictions_lstm_seq24.csv"}
```

The differences are float32 accumulation, i.e. three orders of magnitude below
the model's MAE (≈ 175–200 m³/h for KIT). No research number was replaced.

---

## 6. ai-inference API

| Method | Path | Purpose |
| --- | --- | --- |
| GET | `/health` | liveness: artifact count, torch used, registry version |
| GET | `/models` | compact catalogue (id, name, dataset, seq, metrics) |
| GET | `/models/{id}` | full entry (feature order, scaler, units, metrics, checkpoint hashes) |
| GET | `/datasets` | dataset descriptors (kind, proxy flag, units, timing) |
| GET | `/reference/{dataset}` | reference timeline coverage + live policy |
| POST | `/predict` | one-step-ahead prediction |

`POST /predict` accepts either

```json
{
  "model_id": "tcn-instructor-seq48-v1",
  "timestamps": ["2021-03-31T23:00:00Z", "..."],
  "values": [[2000.5, 9.2, 0.0, 1.0], "..."]
}
```

(explicit window, `values` in registry feature order) or

```json
{"model_id": "lstm-usgs-seq72-v1", "use_reference_history": true, "reference_source": "snapshot"}
```

(ai-inference builds the window from the researched reference series; `live`
additionally appends newer USGS NWIS rows when allowed and reachable).

Response (abridged):

```json
{
  "model_id": "tcn-instructor-seq48-v1",
  "model_version": "1.0.0",
  "prediction": [2410.51],
  "prediction_timestamps": ["2021-04-02T00:00:00Z"],
  "target": "Consumption",
  "target_unit": "m3/h",
  "latency_ms": 3.2,
  "history_used": {"source": "request window", "count": 48,
                   "first_timestamp": "2021-03-31T00:00:00Z",
                   "last_timestamp": "2021-04-01T23:00:00Z"}
}
```

Error contract: `404 MODEL_NOT_FOUND`, `422 INVALID_SHAPE`,
`422 INVALID_WINDOW` (grid/missing values), `409 REFERENCE_UNAVAILABLE`
(snapshot absent or live disabled), `500 ARTIFACT_ERROR` (corrupt artifact —
the service refuses to serve instead of returning a wrong number).

---

## 7. Integrating a future model version

1. Train with the research pipeline (unchanged scripts), keeping the scaler
   statistics with the checkpoint.
2. Re-run `python -m scripts.sync_artifacts export --research-root ../AquaSmart_DL --build`: the new checkpoint is
   discovered automatically if it follows
   `results/<run>/<dataset>/checkpoints/<arch>_seq<N>.pt`.
3. Re-run `python -m scripts.verify_equivalence` — it must pass before the
   entry is published.
4. Restart `ai-inference`; call `POST /api/models/sync` on forecast-service
   (or restart it, `FORECAST_REGISTRY_IMPORT=true`) to mirror the new version.
5. The dashboard lists it on **Model registry** immediately; incompatible
   series are refused by the existing guards.

No Java code change is needed to add a compatible model version, which is the
point of keeping the registry data-driven.
