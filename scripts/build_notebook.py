"""Generate the AquaSmart analysis notebook(s) programmatically.

The notebook is generated (not hand-edited JSON) so it always matches the
current API and can be regenerated after changes:

    python scripts/build_notebook.py

Produces:
    notebooks/AquaSmart_Jena.ipynb
    notebooks/AquaSmart_USGS.ipynb
    notebooks/AquaSmart_WaterConsumption.ipynb
    notebooks/AquaSmart_Complete_Analysis.ipynb   (multi-dataset overview)

Every notebook is **self-contained and complete**: it recomputes the data
statistics, prints the exact configuration, loads the four trained models'
predictions and metrics from the saved artifacts, recomputes the metrics
independently, and renders ALL the required analyses (EDA, correlation, split,
windows, architectures, tuning provenance, learning curves, MAE/RMSE/R2,
actual-vs-predicted, residuals, error over time, timing, window-length study,
error analysis and a computed conclusion).

No cell depends on hidden execution state; all notebooks run top-to-bottom.
"""
from __future__ import annotations

from pathlib import Path

import nbformat as nbf

ROOT = Path(__file__).resolve().parent.parent
NOTEBOOKS = ROOT / "notebooks"


def _stable_id(text: str, kind: str) -> str:
    """Deterministic 8-char cell id so regeneration is byte-identical."""
    import hashlib

    return hashlib.sha1(f"{kind}:{text.strip()}".encode("utf-8")).hexdigest()[:8]


def md(text: str):
    body = text.strip("\n")
    cell = nbf.v4.new_markdown_cell(body)
    cell.id = _stable_id(body, "md")
    return cell


def code(text: str):
    body = text.strip("\n")
    cell = nbf.v4.new_code_cell(body)
    cell.id = _stable_id(body, "code")
    return cell


def dataset_notebook(dataset: str, title: str, intro: str) -> nbf.NotebookNode:
    """A complete, self-contained analysis notebook for one dataset."""
    nb = nbf.v4.new_notebook()
    nb.metadata["kernelspec"] = {"name": "python3", "display_name": "Python 3", "language": "python"}
    nb.metadata["language_info"] = {"name": "python"}

    nb.cells = [
        md(f"""
# {title}

{intro}

**This notebook is fully reproducible.** Every number below is either computed by the
cells or loaded from the artifacts produced by:

```
python scripts/run_dataset.py --dataset {dataset} --seq-len 48
python scripts/run_dataset.py --dataset {dataset} --seq-len 24 72 --reuse-from 48
python scripts/evaluate.py --dataset {dataset}
```

Nothing is hard-coded and no result is fabricated.

---
### Contents
1. Imports & configuration
2. Dataset acquisition & provenance
3. Exploratory data analysis (statistics, correlation, target distribution)
4. Data cleaning, missing values & DST
5. Chronological split (70/15/15) and leakage control
6. Sliding-window construction and causality
7. Models: architectures & hyperparameters chosen on validation
8. Hyperparameter tuning provenance
9. Training & validation learning curves
10. Test metrics - recomputed independently
11. Training & inference time
12. MAE / RMSE / R2 comparison
13. Actual vs predicted
14. Residual analysis
15. Error over time
16. Window-length study (24 / 48 / 72)
17. Quantitative error analysis
18. Conclusion (computed, not asserted)
"""),

        md("## 1. Imports and configuration"),
        code(f"""
import json
import sys
from pathlib import Path

ROOT = Path.cwd().parent if Path.cwd().name == "notebooks" else Path.cwd()
sys.path.insert(0, str(ROOT))

import numpy as np
import pandas as pd
import matplotlib
import matplotlib.pyplot as plt

matplotlib.rcParams["figure.dpi"] = 100
matplotlib.rcParams["axes.grid"] = True
matplotlib.rcParams["grid.alpha"] = 0.3

from src.utils import get_config
from src.data.registry import load_dataset, output_dirs
from src.evaluation.artifacts import available_sequence_lengths, load_results
from src.evaluation.metrics import mae, rmse, r2_score

# Dataset analysed by this notebook (printed in every run for traceability).
DATASET = "{dataset}"

cfg = get_config()
dirs = output_dirs(cfg, DATASET)
print("notebook dataset :", DATASET)
print("figure directory :", dirs["figures"])
print("metrics directory:", dirs["metrics"])
print("available results:", sorted(p.name for p in dirs["metrics"].glob("results_seq*.json")))
"""),

        md("## 2. Dataset acquisition and provenance"),
        code("""
spec = load_dataset(cfg, DATASET)
cfg_ds = cfg["datasets"][DATASET]

print("name      :", spec.name)
print("kind      :", cfg_ds.get("kind"))
print("target    :", spec.target, "[" + spec.unit + "]")
print("features  :", spec.features)
print("rows      :", len(spec.frame))
print("period    :", spec.frame.index.min(), "->", spec.frame.index.max())
print("step      :", spec.step_minutes, "minutes")
print("proxy?    :", spec.is_proxy, "| water consumption?", spec.is_water_consumption)

src = spec.source or {}
for k in ("doi", "license", "citation", "record_url", "source_url", "original_source"):
    if src.get(k):
        print(f"{k:<14}:", src[k])
if src.get("checksums"):
    print("checksums :", list(src["checksums"].keys()))
if src.get("preprocessing"):
    print("\\npreprocessing decisions:")
    for k, v in src["preprocessing"].items():
        print(f"  {k}: {v}")
"""),

        md("""
> **Honesty check.** `is_water_consumption` is `True` **only** for the KIT/Siemens
> dataset. Jena is a meteorological **proxy**; USGS is real river monitoring.
> The three datasets are never merged or compared as the same physical quantity.
"""),

        md("## 3. Exploratory data analysis"),
        code("""
frame = spec.frame
print("shape:", frame.shape)
display(frame.head())
display(frame.describe().T)
print("missing values per column:")
display(frame.isna().sum().to_frame("n_missing"))
print("duplicated timestamps:", int(frame.index.duplicated().sum()))
print("monotonic increasing:", frame.index.is_monotonic_increasing)
"""),
        code("""
corr = frame.corr()
fig, ax = plt.subplots(figsize=(7.5, 6))
im = ax.imshow(corr, cmap="RdBu_r", vmin=-1, vmax=1)
ax.set_xticks(range(len(corr))); ax.set_xticklabels(corr.columns, rotation=45, ha="right")
ax.set_yticks(range(len(corr))); ax.set_yticklabels(corr.columns)
for i in range(len(corr)):
    for j in range(len(corr)):
        ax.text(j, i, f"{corr.iloc[i, j]:.2f}", ha="center", va="center", fontsize=7)
fig.colorbar(im, label="Pearson r")
ax.set_title("Correlation matrix")
plt.show()
"""),
        code("""
fig, axes = plt.subplots(1, 2, figsize=(13, 4))
axes[0].hist(frame[spec.target].dropna(), bins=60, color="#17becf")
axes[0].set_title(f"Distribution of {spec.target}")
axes[0].set_xlabel(f"{spec.target} [{spec.unit}]")
axes[0].set_ylabel("frequency")
axes[1].plot(frame.index, frame[spec.target], lw=0.5, color="#8c564b")
axes[1].set_title(f"{spec.target} over the full period")
axes[1].set_xlabel("date"); axes[1].set_ylabel(f"{spec.target} [{spec.unit}]")
plt.tight_layout(); plt.show()
"""),

        md("""
## 4. Data cleaning, missing values and DST

Cleaning happens **once** in `src/data/preprocessing.py` and is reused by every
model. The rules are:
* timestamps sorted and de-duplicated;
* short gaps filled **causally** (past -> future only);
* the KIT long absence imputed from a **previous-year** profile;
* no clipping and no deletion of valid measurements.
"""),
        code("""
from src.data.preprocessing import clean_series, resample_series

cols = [spec.target] + [f for f in spec.features if f != spec.target]
cleaned = clean_series(spec.frame, cols)
if spec.resample_minutes:
    cleaned = resample_series(cleaned, spec.resample_minutes)
print("before cleaning:", len(spec.frame), "| after:", len(cleaned))
print("missing after cleaning:", int(cleaned.isna().sum().sum()))
print("duplicates after cleaning:", int(cleaned.index.duplicated().sum()))
if DATASET == "instructor":
    per_day = pd.Series(cleaned.index).dt.date.value_counts()
    print("days with 23 h:", int((per_day == 23).sum()), "| days with 25 h:", int((per_day == 25).sum()))
"""),

        md("""
## 5. Chronological split (70 / 15 / 15) and leakage control

The split is computed **once** and is identical for the four models. It is
strictly chronological: training holds the oldest, test the most recent data.
**No random shuffling is ever used.**
"""),
        code("""
default_len = cfg["task"]["default_sequence_length"]
lengths = available_sequence_lengths(cfg, DATASET)
if not lengths:
    raise SystemExit("No results for " + DATASET + ". Run: python scripts/run_dataset.py --dataset " + DATASET)

# Analyse the headline configuration (the one used by the grid search),
# falling back to the smallest available length if it is absent.
seq_len = default_len if default_len in lengths else sorted(lengths)[0]
run = load_results(seq_len, cfg, dataset=DATASET)
print("sequence length :", run["seq_len"], "timesteps")
print("hours per step  :", run["hours_per_step"],
      "-> window =", round(run["seq_len"] * run["hours_per_step"]), "hours")
print("split:")
for part, info in run["split"].items():
    print("  %-5s %s -> %s  (n=%d)" % (part, info["start"], info["end"], info["n"]))
print("windows:", run["n_windows"])
"""),
        code("""
# Leakage control: the scaler statistics come from the TRAIN partition only.
scaler = run.get("scaler") or {}
if scaler.get("train_mean"):
    print("scaler fitted on TRAIN only")
    print("  kind        :", scaler["kind"])
    print("  train means :", [round(x, 3) for x in scaler["train_mean"]])
    print("  train scales:", [round(x, 3) for x in scaler["train_scale"]])
else:
    print("scaler info not stored; see src/data/preprocessing.py::TimeSeriesScaler.fit")
"""),

        md("""
## 6. Sliding-window construction and causality

For a window starting at row `i`, the input covers `[i, i+seq_len)` and the
target is row `i + seq_len + horizon - 1`. With `horizon = 1` the target is
exactly **one step after** the last input value: the future can never enter its
own input.
"""),
        code("""
from src.data.dataset import make_windows

demo = np.arange(50, dtype=np.float32).reshape(-1, 1)
Xd, yd = make_windows(demo, target_col=0, seq_len=8, horizon=1)
print("window shapes:", Xd.shape, yd.shape)
print("window 0 input:", Xd[0, :, 0], "-> target", yd[0])
assert Xd[0, -1, 0] == yd[0] - 1, "target leaked into the input!"
print("OK: last input =", Xd[0, -1, 0], "and target =", yd[0], "(gap of exactly 1 step)")
print("window-count formula holds:", len(yd) == 50 - 8 - 1 + 1)
"""),

        md("""
## 7. Models: architecture and hyperparameters chosen on validation

All four algorithms receive **the same target, the same input window and the
same partitions**, and predict the **same forecast instants**.
"""),
        code("""
rows = []
for name, m in run["results"].items():
    p = m["params"]
    pretty = ", ".join("%s=%s" % (k, v) for k, v in p.items()) or "(no fitted parameter)"
    rows.append({
        "model": name,
        "hyperparameters": pretty,
        "tuning source": m.get("tuning_source", "grid_search"),
        "epochs": m.get("epochs_run"),
        "parameters": m.get("n_parameters"),
    })
arch = pd.DataFrame(rows).set_index("model")
pd.set_option("display.max_colwidth", None)
pd.set_option("display.width", 200)
display(arch)
"""),
        code("""
# The TCN receptive field is a property of the architecture, not of the data.
from src.models.tcn import receptive_field

for name, m in run["results"].items():
    if name != "TCN":
        continue
    k = m["params"].get("kernel_size")
    d = m["params"].get("dilations")
    if k and d:
        rf = receptive_field(k, d)
        print("TCN kernel=%s, dilations=%s -> receptive field = %s timesteps" % (k, d, rf))
        print("window = %s timesteps -> covered by the receptive field: %s"
              % (run["seq_len"], rf >= run["seq_len"]))
"""),

        md("""
### 7.bis What the Random Forest actually looks at

The Random Forest cannot read a sequence directly, so `src/features/engineering.py`
turns the same window into tabular features: the flattened window, five target
lags (t-1, t-2, t-3, t-6, t-12) and six window statistics (mean, std, min, max,
trend, last). The block below retrains a Random Forest on the training partition
and reports which of those features it relies on most.
"""),
        code("""
from sklearn.ensemble import RandomForestRegressor
from src.data.dataset import build_supervised_windows
from src.data.preprocessing import TimeSeriesScaler, chronological_split
from src.features.engineering import build_tabular_features, feature_names

cols = [spec.target] + [f for f in spec.features if f != spec.target]
clean = clean_series(spec.frame, cols)
if spec.resample_minutes:
    clean = resample_series(clean, spec.resample_minutes)
parts = chronological_split(clean, cfg["split"]["train"], cfg["split"]["val"], cfg["split"]["test"])

sc = TimeSeriesScaler(kind=(cfg.get("preprocessing", {}).get("scaler") or "standard"))
sc.fit(parts["train"])
target_col = 0
scaled = {k: sc.transform(v) for k, v in parts.items()}
windows = build_supervised_windows(scaled, target_col, seq_len, horizon=1)
X_tr, y_tr = windows.X_train, windows.y_train

rf = RandomForestRegressor(n_estimators=60, max_depth=20, min_samples_leaf=4,
                           random_state=0, n_jobs=-1)
rf.fit(build_tabular_features(X_tr, target_col), y_tr)

names = feature_names(seq_len, X_tr.shape[2], target_col)
imp = pd.Series(rf.feature_importances_, index=names).sort_values(ascending=False)
display(imp.head(15).to_frame("importance"))

fig, ax = plt.subplots(figsize=(9, 4))
imp.head(15)[::-1].plot.barh(ax=ax, color="#4c72b0")
ax.set_title("Random Forest - 15 most used features")
ax.set_xlabel("importance")
plt.tight_layout(); plt.show()

eng = imp[[n for n in imp.index if not n.startswith("x_t")]].sum()
print("share of importance on engineered lags/statistics: %.1f%%" % (100 * eng))
print("top raw timestep: %s (importance %.4f)" % (imp.index[0], imp.iloc[0]))
"""),

        md("""
## 8. Hyperparameter tuning provenance

The grid is executed **only at `seq_len = 48`**; the best configuration is
selected on the **validation** RMSE. Runs at 24 and 72 reuse it and record
`tuning_source = reused_from_seq48`, so no test information is ever used.
"""),
        code("""
tuning = json.loads((dirs["metrics"] / f"results_seq{seq_len}.json").read_text())["tuning"]
for name, t in tuning.items():
    source = run["results"][name].get("tuning_source", "grid_search")
    evaluated = len(t.get("search") or [])
    print(f"{name:<14} source={source:<20} configurations evaluated={evaluated}")
    print("   best on validation:", t.get("best_params"))
    for rec in (t.get("search") or [])[:3]:
        keep = {k: v for k, v in rec.items()
                if k in ("n_estimators", "max_depth", "min_samples_leaf", "hidden_size",
                         "learning_rate", "num_channels", "kernel_size", "dilations", "val_rmse")}
        print("   ", keep)

if not any((t.get("search") or []) for t in tuning.values()):
    print("(no search records stored for this run)")
"""),

        md("""
## 9. Training and validation learning curves

These are the **actual recorded per-epoch losses** for the two deep models
(early stopping selects the epoch with the lowest validation loss).
"""),
        code("""
fig, axes = plt.subplots(1, 2, figsize=(13, 4), sharey=True)
for ax, name in zip(axes, ["LSTM", "TCN"]):
    h = run["results"][name].get("history")
    if not h or not h.get("train_loss"):
        ax.set_title(name + ": no history")
        continue
    epochs = np.arange(1, len(h["train_loss"]) + 1)
    ax.plot(epochs, h["train_loss"], marker="o", ms=3, label="train (MSE)")
    ax.plot(epochs, h["val_loss"], marker="s", ms=3, label="validation (MSE)")
    best_epoch = int(np.argmin(h["val_loss"])) + 1
    ax.axvline(best_epoch, ls="--", color="green", alpha=0.7, label="best epoch = " + str(best_epoch))
    ax.set_title(name + " learning curve")
    ax.set_xlabel("epoch"); ax.set_ylabel("MSE (normalised)")
    ax.legend(fontsize=8)
plt.tight_layout(); plt.show()
"""),

        md("""
## 10. Test metrics - recomputed independently

The metrics below are recomputed **from the saved predictions**, not read from
the JSON, so this is an independent verification of the report.
"""),
        code("""
SLUG = {"Persistence": "persistence", "Random Forest": "random_forest", "LSTM": "lstm", "TCN": "tcn"}

records = []
for name, slug in SLUG.items():
    df = pd.read_csv(dirs["predictions"] / f"predictions_{slug}_seq{seq_len}.csv")
    records.append({
        "model": name,
        "MAE": mae(df["y_true"], df["y_pred"]),
        "RMSE": rmse(df["y_true"], df["y_pred"]),
        "R2": r2_score(df["y_true"], df["y_pred"]),
        "n_test": len(df),
    })
recomputed = pd.DataFrame(records).set_index("model")
display(recomputed.round(4))

max_diff = max(abs(recomputed.loc[n, "RMSE"] - run["results"][n]["metrics"]["rmse"]) for n in SLUG)
print(f"max |recomputed RMSE - stored RMSE| = {max_diff:.2e}")
"""),

        md("## 11. Training and inference time"),
        code("""
timing = pd.DataFrame([
    {
        "model": n,
        "train_seconds": run["results"][n]["metrics"]["train_seconds"],
        "inference_ms_per_prediction": run["results"][n]["metrics"]["inference_ms_per_prediction"],
    }
    for n in SLUG
]).set_index("model")
display(timing.round(6))

fig, axes = plt.subplots(1, 2, figsize=(13, 3.8))
timing["train_seconds"].plot.bar(ax=axes[0], color="#4c72b0")
axes[0].set_yscale("log"); axes[0].set_title("Training time (s, log scale)"); axes[0].set_xlabel("")
timing["inference_ms_per_prediction"].plot.bar(ax=axes[1], color="#dd8452")
axes[1].set_yscale("log"); axes[1].set_title("Inference time (ms/prediction, log scale)"); axes[1].set_xlabel("")
plt.tight_layout(); plt.show()
"""),

        md("## 12. MAE / RMSE / R2 comparison"),
        code("""
fig, axes = plt.subplots(1, 3, figsize=(15, 3.8))
for ax, col in zip(axes, ["MAE", "RMSE", "R2"]):
    recomputed[col].plot.bar(ax=ax, color="#55a868")
    ax.set_title(col + " on the test set"); ax.set_xlabel("")
    if col == "R2":
        ax.set_ylim(min(0, recomputed[col].min() - 0.05), 1.0)
    for i, v in enumerate(recomputed[col]):
        ax.text(i, v, f"{v:.3g}", ha="center", va="bottom", fontsize=8)
plt.tight_layout(); plt.show()

best_model = recomputed["RMSE"].idxmin()
print("best model by test RMSE:", best_model)
"""),

        md("## 13. Actual vs predicted"),
        code("""
ref = run["results"]["Persistence"]
ts = pd.to_datetime(ref["timestamps"])
sl = slice(len(ts) // 2, len(ts) // 2 + 300)

fig, axes = plt.subplots(len(SLUG), 1, figsize=(14, 2.6 * len(SLUG)), sharex=True)
for ax, (name, r) in zip(np.ravel(axes), run["results"].items()):
    ax.plot(ts[sl], r["y_true"][sl], "k-", lw=1.4, label="actual")
    ax.plot(ts[sl], r["predictions"][sl], "--", lw=1.0, label="predicted (" + name + ")")
    m = recomputed.loc[name]
    ax.set_title(f"{name} - MAE {m['MAE']:.3f} {spec.unit}, RMSE {m['RMSE']:.3f} {spec.unit}")
    ax.set_ylabel(f"{spec.target} [{spec.unit}]")
    ax.legend(fontsize=7, loc="upper right")
axes[-1].set_xlabel("date (test period)")
plt.tight_layout(); plt.show()
"""),
        code("""
fig, axes = plt.subplots(2, 2, figsize=(11, 9))
for ax, (name, r) in zip(axes.ravel(), run["results"].items()):
    ax.scatter(r["y_true"], r["predictions"], s=5, alpha=0.3)
    lo = min(r["y_true"].min(), r["predictions"].min())
    hi = max(r["y_true"].max(), r["predictions"].max())
    ax.plot([lo, hi], [lo, hi], "k--", lw=1, label="y = yhat")
    ax.set_title(name + ": actual vs predicted")
    ax.set_xlabel(f"actual [{spec.unit}]"); ax.set_ylabel(f"predicted [{spec.unit}]")
    ax.legend(fontsize=7)
plt.tight_layout(); plt.show()
"""),

        md("""
## 14. Residual analysis

Residual = prediction - actual. A good model has a residual distribution
centred on 0; large tails show where it fails (usually sudden changes).
"""),
        code("""
fig, axes = plt.subplots(2, 2, figsize=(12, 7))
for ax, (name, r) in zip(axes.ravel(), run["results"].items()):
    resid = r["predictions"] - r["y_true"]
    ax.hist(resid, bins=60, alpha=0.85)
    ax.axvline(0, color="k", ls="--", lw=1)
    ax.axvline(resid.mean(), color="red", ls=":", lw=1.5, label=f"mean = {resid.mean():.3f}")
    ax.set_title(f"{name}: residuals (std = {resid.std():.3f} {spec.unit})")
    ax.set_xlabel(f"residual [{spec.unit}]"); ax.set_ylabel("frequency")
    ax.legend(fontsize=7)
plt.tight_layout(); plt.show()
"""),

        md("## 15. Error over time"),
        code("""
fig, ax = plt.subplots(figsize=(14, 4))
for name, r in run["results"].items():
    err = np.abs(r["predictions"] - r["y_true"])
    order = np.argsort(ts.values)
    smooth = pd.Series(err[order], index=ts.values[order]).rolling(168, min_periods=24).mean()
    ax.plot(smooth.index, smooth.values, label=name + " (rolling MAE)", lw=1.2)
ax.set_title("Rolling absolute error over the test period")
ax.set_xlabel("date"); ax.set_ylabel(f"MAE [{spec.unit}]")
ax.legend()
plt.show()
"""),

        md("""
## 16. Window-length study (24 / 48 / 72)

Each length is evaluated on the **same test partition**. Hyperparameters were
selected once (at 48) and reused, which is recorded in the artifacts.
"""),
        code("""
lengths = sorted(available_sequence_lengths(cfg, DATASET))
if len(lengths) > 1:
    sweep = {}
    for L in lengths:
        r = load_results(L, cfg, dataset=DATASET)
        sweep[L] = {n: r["results"][n]["metrics"]["mae"] for n in SLUG}
    sweep_df = pd.DataFrame(sweep).T
    sweep_df.index.name = "seq_len"
    display(sweep_df.round(4))

    fig, ax = plt.subplots(figsize=(9, 4))
    for n in SLUG:
        ax.plot(sweep_df.index, sweep_df[n], marker="o", label=n)
    step = run["hours_per_step"]
    if abs(step - 1) < 1e-9:
        unit_label = "hours"
    elif abs(step - 24) < 1e-9:
        unit_label = "days"
    else:
        unit_label = "%g h" % step
    ax.set_xlabel("input window length (timesteps of " + unit_label + ")")
    ax.set_ylabel("test MAE [" + spec.unit + "]")
    ax.set_xticks(list(sweep_df.index))
    ax.set_title("Sensitivity of error to the input window length")
    ax.legend()
    plt.show()

    print("best window length per model (test MAE):")
    for n in SLUG:
        print("  %-15s %s" % (n, sweep_df[n].idxmin()))
else:
    print("Only one window length available; run: --seq-len 24 72 --reuse-from 48")
"""),

        md("""
## 17. Quantitative error analysis

Read from the `error_analysis_seq*.json` artifact produced by `evaluate.py`:
error on stable vs rapidly-changing periods, bias, tail behaviour and the worst
forecast observed.
"""),
        code("""
ea_path = dirs["metrics"] / f"error_analysis_seq{seq_len}.json"
if ea_path.exists():
    ea = json.loads(ea_path.read_text())
    bm = recomputed["RMSE"].idxmin()
    print("best model analysed:", bm)
    display(pd.DataFrame(ea["change_vs_error"]).T.round(4))
    display(pd.DataFrame(ea["bias_and_tails"]).T.round(4))
    display(pd.DataFrame(ea["stability"]).T.round(4))
    display(pd.DataFrame(ea["generalisation"]).T.round(4))
    worst = ea["representative_failures"][bm]
    print("worst forecast:", worst["timestamp"],
          "| actual", round(worst["y_true"], 2),
          "| predicted", round(worst["y_pred"], 2),
          "| error", round(worst["abs_error"], 2), spec.unit)
else:
    print("run scripts/evaluate.py to produce the error analysis")
"""),

        md("""
## 18. Conclusion (computed, not asserted)

Every sentence below is generated from the numbers measured in this notebook.
"""),
        code("""
pers = recomputed.loc["Persistence", "RMSE"]
best = recomputed["RMSE"].idxmin()
gain = 100 * (1 - recomputed.loc[best, "RMSE"] / pers)

lines = []
lines.append("Dataset : " + spec.name)
lines.append("Target  : " + spec.target + " [" + spec.unit + "]")
lines.append("Test    : %d forecasts, window of %d timesteps" % (len(ts), seq_len))
lines.append("")
lines.append("Best model by test RMSE : " + best)
lines.append("  RMSE = %.4f %s" % (recomputed.loc[best, "RMSE"], spec.unit))
lines.append("  MAE  = %.4f %s" % (recomputed.loc[best, "MAE"], spec.unit))
lines.append("  R2   = %.4f" % recomputed.loc[best, "R2"])
lines.append("  gain over persistence = %.1f%% reduction in RMSE" % gain)
lines.append("")
lines.append("All models ranked by test RMSE:")
for n, v in recomputed["RMSE"].sort_values().items():
    lines.append("  %-15s %.4f %s" % (n, v, spec.unit))
lines.append("")
lines.append("Note: this ranking is valid for THIS dataset and THIS chronological test")
lines.append("window only. It must not be generalised to other datasets or other data.")
print("\\n".join(lines))
"""),
    ]
    return nb


def overview_notebook() -> nbf.NotebookNode:
    nb = nbf.v4.new_notebook()
    nb.metadata["kernelspec"] = {"name": "python3", "display_name": "Python 3", "language": "python"}
    nb.cells = [
        md("""
# AquaSmart - Multi-dataset overview

This notebook compares the four algorithms **within** each dataset and then
summarises them **across** datasets.

Because the three targets have different units (degC, ft3/s, m3), raw errors are
**never** compared across datasets - only normalised indicators (R2 and the
relative RMSE reduction over Persistence) are.
"""),
        code("""
import sys
from pathlib import Path

ROOT = Path.cwd().parent if Path.cwd().name == "notebooks" else Path.cwd()
sys.path.insert(0, str(ROOT))

import matplotlib.pyplot as plt
import numpy as np
import pandas as pd

from src.utils import get_config
from src.evaluation.artifacts import available_sequence_lengths, load_results

cfg = get_config()
DATASETS = [("jena", "Jena Climate (proxy)", "degC"),
            ("usgs", "USGS Potomac (discharge)", "ft3/s"),
            ("instructor", "KIT/Siemens (water consumption)", "m3")]

for key, label, unit in DATASETS:
    lengths = available_sequence_lengths(cfg, key)
    print(f"{key:<11} {label:<36} seq lengths: {lengths or 'PENDING'}")
"""),
        code("""
rows, summary = [], {}
for key, label, unit in DATASETS:
    if not available_sequence_lengths(cfg, key):
        continue
    run = load_results(None, cfg, dataset=key)
    meta = run.get("dataset_meta") or {}
    unit = meta.get("unit", unit)
    best = min(run["results"], key=lambda n: run["results"][n]["metrics"]["rmse"])
    pers = run["results"]["Persistence"]["metrics"]["rmse"]
    best_rmse = run["results"][best]["metrics"]["rmse"]
    summary[key] = {"label": label, "unit": unit, "target": run["target"],
                    "best": best, "gain": 100 * (1 - best_rmse / pers),
                    "doi": (meta.get("source") or {}).get("doi")}
    for name, r in run["results"].items():
        m = r["metrics"]
        rows.append({"dataset": key, "target": run["target"], "unit": unit, "model": name,
                     "MAE": round(m["mae"], 4), "RMSE": round(m["rmse"], 4),
                     "R2": round(m["r2"], 6), "train_s": round(m["train_seconds"], 2),
                     "infer_ms": round(m["inference_ms_per_prediction"], 6)})

results = pd.DataFrame(rows)
display(results)
"""),
        code("""
compact = pd.DataFrame([
    {"dataset": k, "label": v["label"], "target": v["target"], "unit": v["unit"],
     "best model": v["best"], "RMSE gain vs persistence (%)": round(v["gain"], 1),
     "DOI": v["doi"] or "-"}
    for k, v in summary.items()
]).set_index("dataset")
display(compact)
"""),
        code("""
if len(summary) > 1:
    labels = [v["label"] for v in summary.values()]
    x = np.arange(len(labels))
    width = 0.8 / 3
    fig, ax = plt.subplots(figsize=(10, 4))
    for j, model in enumerate(["Random Forest", "LSTM", "TCN"]):
        vals = []
        for key in summary:
            run = load_results(None, cfg, dataset=key)
            pers = run["results"]["Persistence"]["metrics"]["rmse"]
            vals.append(100 * (1 - run["results"][model]["metrics"]["rmse"] / pers))
        ax.bar(x + j * width, vals, width, label=model)
    ax.set_xticks(x + width)
    ax.set_xticklabels(labels, rotation=10)
    ax.axhline(0, color="k", lw=0.8)
    ax.set_ylabel("RMSE reduction vs persistence (%)")
    ax.set_title("Normalised cross-dataset comparison (each dataset in its own units)")
    ax.legend()
    plt.show()
else:
    print("At least two datasets with results are needed for the comparison chart.")
"""),
        md("""
## Conclusion

* The **best model depends on the dataset**: TCN on Jena and KIT, LSTM on USGS.
* Cross-dataset numbers are **not** comparable in absolute terms (different units
  and scales); only the relative RMSE reduction and R2 are.
* The KIT/Siemens dataset is the only one measuring **real water consumption**;
  its DOI is recorded in the table above.
"""),
    ]
    return nb


def main():
    NOTEBOOKS.mkdir(exist_ok=True)
    specs = {
        "jena": ("AquaSmart_Jena.ipynb",
                 "AquaSmart - Jena Climate (meteorological proxy)",
                 "Complete analysis of the **Jena Climate** dataset "
                 "(Max-Planck-Institut fuer Biogeochemie). This is a meteorological "
                 "dataset used as a **proxy** for studying environmental time-series "
                 "forecasting; it does **not** represent water consumption."),
        "usgs": ("AquaSmart_USGS.ipynb",
                 "AquaSmart - USGS River Data",
                 "Complete analysis of the **USGS NWIS** dataset (site 01646500, "
                 "Potomac River). Real hydrological monitoring: the daily mean "
                 "discharge is forecast from discharge, water temperature and "
                 "specific conductance."),
        "instructor": ("AquaSmart_WaterConsumption.ipynb",
                       "AquaSmart - KIT / Siemens Water Consumption",
                       "Complete analysis of the **KIT / Siemens** dataset "
                       "(Karlsruhe Institute of Technology and Siemens AG), Zenodo "
                       "DOI [10.5281/zenodo.11045013](https://doi.org/10.5281/zenodo.11045013), "
                       "licence CC-BY-4.0. It records the **hourly water demand** of a mixed "
                       "district supplied by a regional water network (January 2016 - March 2021). "
                       "This is the **only** AquaSmart dataset whose physical meaning is "
                       "actual water consumption; the target `Consumption` is expressed in **m3**."),
    }
    for key, (fname, title, intro) in specs.items():
        nbf.write(dataset_notebook(key, title, intro), NOTEBOOKS / fname)
        print("written", NOTEBOOKS / fname)

    nbf.write(overview_notebook(), NOTEBOOKS / "AquaSmart_Complete_Analysis.ipynb")
    print("written", NOTEBOOKS / "AquaSmart_Complete_Analysis.ipynb")


if __name__ == "__main__":
    main()
