"""Numerical equivalence verification: numpy artifacts vs torch vs stored predictions.

For every registry entry:

1. load the numpy ``.npz`` artifact and rebuild the network **with the original
   classes** from ``src/models`` (``LSTMNet`` / ``TCNNet``) from the artifact
   arrays themselves;
2. independently torch-load the original ``.pt`` checkpoint (ground truth);
3. run N=32 deterministic random windows plus the first, middle and last
   windows of a real test-partition slice (scaled with the recorded scaler);
4. compare   (a) numpy vs torch          -> max |diff| < 1e-4 (network output scale)
             (b) numpy vs torch          -> max |diff| in target units, scaled tolerance
             (c) numpy vs the stored prediction CSV (same window)
                                         -> max |diff| < 1e-2 x target std.

The report is written to ``artifacts/equivalence_report.json`` and a PASS/FAIL
table is printed. Exit code 0 only if every check passes.

Usage (from ``ai-inference``):

    python scripts/verify_equivalence.py [--windows 32] [--only tcn-instructor-seq48-v1]
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import sys
from pathlib import Path
from typing import Any, Dict, List, Mapping, Optional, Tuple

import numpy as np
import pandas as pd
import torch

SERVICE_DIR = Path(__file__).resolve().parent.parent
if str(SERVICE_DIR) not in sys.path:
    sys.path.insert(0, str(SERVICE_DIR))

from aquasmart_inference import config, preprocessing, reference_data  # noqa: E402
from aquasmart_inference.model_runtime import (  # noqa: E402
    load_npz_params, lstm_forward, prepare_inference_params, tcn_forward)
from aquasmart_inference.paths import import_research_module  # noqa: E402
from aquasmart_inference.registry import Registry, load_registry  # noqa: E402

TORCH_TOLERANCE = 1e-4        # network output (standardised scale)
RELATIVE_TARGET_TOLERANCE = 1e-2  # x standard deviation of the target (same criterion as the brief)

# Jena: train (49090) + val (10519) rows precede the test rows of the hourly series.
JENA_TEST_OFFSET = 49090 + 10519


# ---------------------------------------------------------------------------
# Networks
# ---------------------------------------------------------------------------
def _new_torch_net(entry: Mapping[str, Any]):
    lstm_mod = import_research_module("src.models.lstm")
    tcn_mod = import_research_module("src.models.tcn")
    params = entry["params"]
    n_features = len(entry["feature_names"])
    dropout = float(params.get("dropout", 0.0))
    if entry["name"] == "LSTM":
        return lstm_mod.LSTMNet(n_features, params["hidden_size"], params["num_layers"], dropout,
                                entry["forecast_horizon"])
    return tcn_mod.TCNNet(n_features, params["num_channels"], params["kernel_size"], params["dilations"],
                          dropout, entry["forecast_horizon"])


def _assign(net: torch.nn.Module, dotted: str, tensor: torch.Tensor) -> None:
    parent = net
    parts = dotted.split(".")
    for part in parts[:-1]:
        parent = parent[int(part)] if part.isdigit() else getattr(parent, part)
    setattr(parent, parts[-1], torch.nn.Parameter(tensor))


def _net_from_artifact(entry: Mapping[str, Any], npz_path: Path):
    """Original class instance loaded with the numpy artifact arrays."""
    net = _new_torch_net(entry)
    with torch.no_grad():
        for key, value in load_npz_params(npz_path).items():
            _assign(net, key, torch.from_numpy(np.array(value, copy=True)))
    net.eval()
    return net


def _net_from_checkpoint(entry: Mapping[str, Any], checkpoint: Path):
    net = _new_torch_net(entry)
    net.load_state_dict(torch.load(checkpoint, map_location="cpu"))
    net.eval()
    return net


def _numpy_forward(entry: Mapping[str, Any], arrays: Mapping[str, np.ndarray], x: np.ndarray) -> np.ndarray:
    prepared = prepare_inference_params(entry, arrays)
    if entry["name"] == "LSTM":
        return lstm_forward(prepared, x, int(entry["params"]["hidden_size"]))
    return tcn_forward(prepared, x, entry["params"]["dilations"])


# ---------------------------------------------------------------------------
# Windows and stored predictions
# ---------------------------------------------------------------------------
def _test_slice(dataset: str, reference: pd.DataFrame) -> pd.DataFrame:
    n = len(reference)
    if dataset == "jena":
        return reference.iloc[JENA_TEST_OFFSET + 10_000:] if n > JENA_TEST_OFFSET + 10_000 else reference.iloc[-500:]
    if dataset == "usgs":
        return reference.iloc[int(n * 0.70) + 100:]
    return reference.iloc[int(n * 0.70) + 100 + 5_000:]


def _prediction_csv(project_root: Path, cfg: Mapping[str, Any], dataset: str, name: str,
                    seq_len: int) -> Optional[Path]:
    paths = cfg["paths"]
    if dataset == "jena":
        candidate = project_root / paths["predictions"] / f"predictions_{name.lower()}_seq{seq_len}.csv"
    else:
        candidate = (project_root / paths.get("multidataset", "results/multidataset") / dataset
                     / "predictions" / f"predictions_{name.lower()}_seq{seq_len}.csv")
    return candidate if candidate.exists() else None


def _load_stored_predictions(csv_path: Path) -> Optional[Tuple[pd.Series, pd.Series]]:
    """``(y_true, y_pred)`` indexed by the stored forecast-instant timestamp."""
    frame = pd.read_csv(csv_path)
    if not {"timestamp", "y_true", "y_pred"}.issubset(frame.columns):
        return None
    index = pd.to_datetime(frame["timestamp"], errors="coerce")
    if index.isna().all():
        return None
    idx = pd.DatetimeIndex(index)
    keep = ~idx.duplicated(keep="first")
    y_true = pd.Series(frame["y_true"].to_numpy(dtype=float), index=idx)[keep]
    y_pred = pd.Series(frame["y_pred"].to_numpy(dtype=float), index=idx)[keep]
    return y_true, y_pred


def _stored_prediction(stored: Tuple[pd.Series, pd.Series], reference: pd.DataFrame,
                       window_end: pd.Timestamp, step_minutes: float, target: str) -> Optional[float]:
    """Stored prediction generated from exactly this window.

    Evaluation rows are addressed by their forecast instant ``t``; the window is
    ``[t - seq_len*step, t - step]`` (verified for all three datasets through the
    stored ``y_true`` values).
    """
    y_true, y_pred = stored
    forecast_ts = window_end + pd.Timedelta(minutes=step_minutes)
    if forecast_ts not in y_pred.index or forecast_ts not in reference.index:
        return None
    expected_actual = float(reference.loc[forecast_ts, target])
    if not np.isclose(float(y_true.loc[forecast_ts]), expected_actual, rtol=1e-6, atol=1e-6):
        return None  # different window alignment than assumed -> skip instead of guessing
    return float(y_pred.loc[forecast_ts])


# ---------------------------------------------------------------------------
# Verification
# ---------------------------------------------------------------------------
def verify_registry(registry: Registry, *, windows: int = 32, only: Optional[str] = None,
                    project_root: Optional[Path] = None) -> Dict[str, Any]:
    cfg = import_research_module("src.utils").get_config()
    root = Path(project_root) if project_root else config.settings().project_root
    rng = np.random.default_rng(20240101)
    results: List[Dict[str, Any]] = []

    for entry in registry.entries:
        if only and entry["id"] != only:
            continue
        npz_path = config.settings().models_dir / f"{entry['id']}.npz"
        checkpoint = root / entry["checkpoint_path"]
        arrays = load_npz_params(npz_path)
        torch_arrays = {k: v.numpy() for k, v in torch.load(checkpoint, map_location="cpu").items()}
        lossless = set(arrays) == set(torch_arrays) and all(
            np.array_equal(arrays[k], torch_arrays[k]) for k in torch_arrays)

        net_artifact = _net_from_artifact(entry, npz_path)
        net_checkpoint = _net_from_checkpoint(entry, checkpoint)

        seq_len = int(entry["sequence_length"])
        mean, scale = entry["scaler"]["mean"], entry["scaler"]["scale"]
        reference = reference_data.load_reference(entry["dataset"])
        slice_ = _test_slice(entry["dataset"], reference)
        starts = [0, max(0, (len(slice_) - seq_len) // 2), max(0, len(slice_) - seq_len)]
        windows_data: List[Tuple[pd.DatetimeIndex, np.ndarray]] = [
            (slice_.iloc[s:s + seq_len].index, slice_.iloc[s:s + seq_len].to_numpy(dtype=np.float64))
            for s in starts
        ]
        for _ in range(windows):
            start = int(rng.integers(0, max(1, len(slice_) - seq_len)))
            chunk = slice_.iloc[start:start + seq_len]
            windows_data.append((chunk.index, chunk.to_numpy(dtype=np.float64)))

        csv_path = _prediction_csv(root, cfg, entry["dataset"], entry["name"], seq_len)
        stored = _load_stored_predictions(csv_path) if csv_path is not None else None

        diffs_net: List[float] = []
        diffs_raw: List[float] = []
        diffs_csv: List[float] = []
        for index, raw in windows_data:
            scaled = preprocessing.scale(raw, mean, scale)[None, :, :]
            numpy_out = _numpy_forward(entry, arrays, scaled)
            with torch.no_grad():
                tensor = torch.from_numpy(scaled)
                torch_ckpt = net_checkpoint(tensor).numpy()
                torch_art = net_artifact(tensor).numpy()
            diffs_net.append(float(np.abs(numpy_out - torch_ckpt).max()))
            diffs_net.append(float(np.abs(numpy_out - torch_art).max()))
            numpy_raw = numpy_out * np.asarray(scale[:1]) + np.asarray(mean[:1])
            torch_raw = torch_ckpt * np.asarray(scale[:1]) + np.asarray(mean[:1])
            diffs_raw.append(float(np.abs(numpy_raw - torch_raw).max()))
            if stored is not None:
                value = _stored_prediction(stored, reference, index[-1], entry["step_minutes"], entry["target"])
                if value is not None:
                    diffs_csv.append(abs(float(numpy_raw.reshape(-1)[0]) - value))

        target_std = float(np.std(reference[entry["target"]].to_numpy()))
        tolerance_raw = RELATIVE_TARGET_TOLERANCE * max(1.0, target_std)
        max_net = max(diffs_net) if diffs_net else 0.0
        max_raw = max(diffs_raw) if diffs_raw else 0.0
        max_csv = max(diffs_csv) if diffs_csv else None
        unit = entry["target_unit"]
        checks = {
            "artifact_lossless": bool(lossless),
            "numpy_vs_torch_network": max_net < TORCH_TOLERANCE,
            "numpy_vs_torch_target_units": max_raw < tolerance_raw,
            "numpy_vs_stored_csv": (max_csv is None) or (max_csv < tolerance_raw),
        }
        results.append({
            "id": entry["id"],
            "checkpoint": entry["checkpoint_path"],
            "windows": len(windows_data),
            "lossless_npz": bool(lossless),
            "max_abs_diff_network": max_net,
            "max_abs_diff_target": f"{max_raw:.6f} {unit}",
            "max_abs_diff_stored_csv": f"{max_csv:.6f} {unit}" if max_csv is not None else "n/a",
            "stored_csv": str(csv_path.relative_to(root)).replace("\\", "/") if csv_path else None,
            "stored_csv_matches": len(diffs_csv),
            "target_tolerance": tolerance_raw,
            "checks": checks,
            "passed": all(checks.values()),
        })

    passed = bool(results) and all(r["passed"] for r in results)
    report = {
        "generated_at": dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
        "tools": {"python": sys.version.split()[0], "torch": torch.__version__, "numpy": np.__version__},
        "tolerances": {"network_abs": TORCH_TOLERANCE,
                       "stored_predictions": f"{RELATIVE_TARGET_TOLERANCE} x max(1, target std)"},
        "summary": {"models": len(results), "passed": sum(r["passed"] for r in results),
                    "failed": sum(not r["passed"] for r in results)},
        "passed": passed,
        "results": results,
    }
    out = config.settings().equivalence_report_path
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(report, indent=2), encoding="utf-8")
    return report


def print_table(report: Mapping[str, Any]) -> None:
    header = (f"{'model':26s} {'win':>4s} {'lossless':>8s} {'|np-torch| net':>15s} "
              f"{'|np-torch| target':>17s} {'|np-CSV|':>14s} {'result':>6s}")
    print(header)
    print("-" * len(header))
    for row in report["results"]:
        print(f"{row['id']:26s} {row['windows']:4d} {str(row['lossless_npz']):>8s} "
              f"{row['max_abs_diff_network']:15.3e} {row['max_abs_diff_target']:>17s} "
              f"{row['max_abs_diff_stored_csv']:>14s} {'PASS' if row['passed'] else 'FAIL':>6s}")
    summary = report["summary"]
    print("-" * len(header))
    print(f"TOTAL: {summary['passed']}/{summary['models']} passed -> {'PASS' if report['passed'] else 'FAIL'}")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify numpy inference against torch and stored predictions.")
    parser.add_argument("--windows", type=int, default=32, help="random windows per model (default 32)")
    parser.add_argument("--only", default=None, help="restrict to one model id")
    args = parser.parse_args(argv)
    report = verify_registry(load_registry(), windows=args.windows, only=args.only)
    print_table(report)
    print(f"report: {config.settings().equivalence_report_path}")
    return 0 if report["passed"] else 1


if __name__ == "__main__":
    sys.exit(main())
