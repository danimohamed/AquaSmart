# AquaSmart — Demo Scenario

> **Scope: original application.** This document describes the baseline before JWT and event delivery. Use the [current deployment and API notes](COMPOSE.md) and [project README](../README.md) for current commands, roles, ports and new services.

A 10-minute script for the oral defence. Every command below was executed
against a real PostgreSQL instance while preparing this document; the numbers
quoted are the actual responses, not illustrations.

**Setup:** Docker Compose (`docs/DEPLOYMENT_GUIDE.md` §1) or the local stack
(§2). Replace `<viewer>` / `<operator>` passwords with your `.env` values.

---

## 0. The one-minute story (say this while the dashboard loads)

> AquaSmart started as a research project comparing LSTM and TCN for water
> forecasting on three datasets. It now runs as five services: a measurement
> service that stores and validates series, a forecasting service that builds
> the model window and archives predictions, an alert service that watches
> thresholds, a Python service that serves the *original* trained artefacts,
> and this dashboard. Nothing was retrained: inference reproduces the research
> predictions to 1e-4.

---

## 1. Dashboard — "what is running" (1 min)

Open <http://localhost:8080>.

Point at the KPI row (**all values read from the APIs**):

* **Metered series 14** — 4 KIT consumption, 3 USGS discharge, 7 Jena proxy.
* **Stored observations 686 K** — the sum of `observationCount`.
* **Archived forecasts 9–10**, **Active alerts 1**.
* **Dependencies strip** — measurement UP, forecast 18 models, ai-inference OK,
  alert UP.

Then the sentence that matters for the grade:

> The three datasets are **not** interchangeable: `m³/h` is real consumption,
> `ft³/s` is river discharge, `°C` is a meteorological proxy — flagged "not
> water" everywhere it appears.

Show **Model inference latency 3.04 ms** (median of the completed forecasts) —
the model call only; the window read is reported separately per forecast.

---

## 2. Measurement series and the physical meaning (1 min)

**Series → "Consumption · m³/h"** (KIT / Siemens).

* badge `m³ water consumption`, `PT1H`, `46,026 observations`,
  `01 Jan 2016 → 01 Apr 2021 23:00 UTC`;
* the area chart is real data; the statistics panel gives min 1.0, max 6,514,
  mean 2,311.11, σ 1,032.25 — identical to `docs/FINAL_AUDIT.md`;
* scroll the table: the last column shows the **multivariate row**
  (`Consumption=1748, Rain=0, Sun=0, Temperature=6`) — that vector is exactly
  what the model consumes.

Say: *"The audit's DST reconciliation (46,026 rows) is what we imported; the
import validator rejects any hole, so a 23-hour day is accepted only with the
documented spring-forward exception."*

---

## 3. Import (optional, 1 min)

**Import** page → **Prefill form** under "USGS Potomac" → attach
`ai-inference/exports/usgs_export.csv` (generated once with `python -m scripts.export_reference_csv --all --out ./exports`) → **Import file**.

Expected callout: `3,652 rows inserted, 0 skipped`, coverage 2010-01-01 →
2019-12-31. Then demonstrate a rejection: rename the frequency to `PT1H` and
show `409 FREQUENCY_MISMATCH` with the first offending line (the service never
interpolates).

---

## 4. Forecasting workspace (2 min)

**Forecast** → series *Consumption · m³/h* → **TCN** → **48 steps** →
**Series history** → **Run forecast**.

Result on screen:

```
1,573.6 m³/h        Forecast instant 02 Apr 2021 00:00 UTC
Model / version     TCN · tcn-instructor-seq48-v1
Input source        SERIES
History window      31 Mar 2021 00:00 UTC → 01 Apr 2021 23:00 UTC
Inference latency   2.39 ms (total 255 ms)
```

Under **Model contract**: the exact training feature order
(`1. Consumption 2. Temperature 3. Rain 4. Sun`), scaler `standard`, the
architecture string with 121-step receptive field, and the test metrics copied
from `results/`.

Switch to **LSTM** and run again: `1,550.8 m³/h` — the two architectures agree
to ~1.5 %, which is the expected behaviour on the last window.

Say: *"The horizon is fixed at 1 step, and the form says why: these are
one-step-ahead models. Any other horizon is rejected with
`409 UNSUPPORTED_HORIZON` — there is no silent multi-step extrapolation."*

---

## 5. Actual vs predicted (2 min)

**Prediction history →** the backtest row (forecast instant `01 Mar 2021`) or
run one with `beforeTimestamp`:

```bash
curl -u operator:<operator> -H 'Content-Type: application/json' \
     -d '{"seriesId":"<kit-series-id>","model":"TCN","modelId":"tcn-instructor-seq48-v1",
          "sequenceLength":48,"horizon":1,"inputSource":"SERIES",
          "beforeTimestamp":"2021-03-01T00:00:00Z"}' \
     http://localhost:8080/forecast/api/predictions
```

Open `/predictions/<id>`:

* **MAE / RMSE / MAPE 18.63 m³/h / 18.63 m³/h / 1.35 %** — computed **by the
  backend** from the stored forecast and the measured value (`1,376.00`).
* the comparison table shows predicted `1,357.37`, actual `1,376.00`,
  error `-18.63`.
* the page states "1 compared point(s) · 0 without a measured value" — for a
  forecast into the future the same page shows `n/a` instead of inventing a
  target.

Say: *"Those metrics are per-forecast, so they are not the test-set MAE of the
paper (174.31 m³/h for TCN-48). Confusing the two would be scientific
dishonesty; the registry page is where the paper's numbers live."*

---

## 6. Alerts (2 min)

**Alerts** page:

1. The **forecast rule** (upper warning 1,500, critical 2,000) already fired:
   `Predicted value 1573.64 m³/h (model TCN) is above the warning threshold`,
   labelled **forecast warning**.
2. Run the forecast a second time → still **one** alert, `occurrences: 2`
   (deduplication bucket = series + metric + direction + day).
3. Press **Acknowledge** → status `ACKNOWLEDGED`, `acknowledged by operator`,
   and the same event is suppressed for 12 h.
4. The **measurement rule** (upper warning 2,000) produced a separate alert
   `Measured value 2096.0 m³/h …`, labelled **measurement violation**.

Say: *"A prediction is a warning about the future, a measurement is a fact.
They are separate metrics, separate rows and separate labels — and the
database enforces the deduplication key with a unique constraint."*

---

## 7. Model registry and integrity (1 min)

**Model registry**: 18 versions (LSTM/TCN × 3 datasets × windows 24/48/72) with
feature order, scaler, version, trained date and **MAE / RMSE / R² from
`results/**/metrics.json`** — e.g. TCN-48 KIT: MAE 174.31, RMSE 238.59,
R² 0.9519.

The banner says Persistence and Random Forest are research comparisons and are
**not** deployable — `forecast-service` refuses them with
`409 MODEL_NOT_DEPLOYABLE`.

If asked how inference is proven faithful:

```bash
cd ai-inference
python -m scripts.verify_equivalence     # 18/18, max diff 1.4e-7
```

---

## 8. System health (30 s)

**System health**: measurement UP, forecast UP (18 models, 10 predictions),
ai-inference OK (18 models), alert UP, and the reference coverage
(`instructor 46,026 rows`, `usgs 3,652`, `jena 70,129`). Anything unreachable
is shown as *unavailable with the reason* rather than a fake number.

---

## 9. Limits to state proactively (1 min)

1. One-step horizon only; no recursive multi-step forecasting.
2. Shared PostgreSQL instance; isolation is by schema ownership + REST.
3. HTTP Basic over plain HTTP — demo-grade security.
4. Jena is a **proxy**; the consumption conclusions rest on KIT.
5. Live USGS access is best effort and cached (NWIS latency ≈ 30 s).
6. Alerts notify via console/webhook; e-mail is a documented stub.
7. Not production-ready merely because it runs locally.

---

## Appendix — the same flow as commands

```bash
B=http://localhost:8080        # docker; or 8081/8082/8083 directly in mode B
V="viewer:<viewer>"; O="operator:<operator>"

curl -u $V $B/measurement/api/series?size=5                  # the catalogue
curl -u $V $B/measurement/api/series/<id>/statistics         # min/max/mean/sigma
curl -u $O -H 'Content-Type: application/json' \
     -d '{"seriesId":"<id>","model":"TCN","modelId":"tcn-instructor-seq48-v1",
          "sequenceLength":48}' $B/forecast/api/predictions    # 201 + values
curl -u $V $B/forecast/api/predictions/<id>/comparison       # MAE/RMSE/MAPE
curl -u $O -H 'Content-Type: application/json' \
     -d '{"seriesId":"<id>","metric":"FORECAST","eventSource":"FORECAST",
          "upperWarning":1500,"upperCritical":2000,"unit":"m3/h","severity":"WARNING"}' \
     $B/alert/api/alerts/rules                                # 201
curl -u $V $B/alert/api/alerts                                # persisted alerts
curl -u $O -X PATCH $B/alert/api/alerts/<alertId>/acknowledge # lifecycle
```

Recorded evidence (screenshots, response bodies) lives in
`infrastructure/e2e-artifacts/`.
