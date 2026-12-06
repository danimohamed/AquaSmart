"""Registry-aware input validation and scaling for prediction windows.

A *history* is the ordered list of observations ending at ``t`` (inclusive).
The model predicts the value at ``t + step`` (one-step-ahead horizon). Every
check below is a hard contract: models trained on one feature order/scaler must
never silently consume another dataset's window.
"""
from __future__ import annotations

import math
from dataclasses import dataclass, field
from typing import Any, Dict, List, Mapping, Sequence

import numpy as np
import pandas as pd

from .errors import InvalidInput

# Timestamps are accepted with or without a UTC offset; naive values are
# interpreted as UTC. Comparison tolerance for frequency checks (float noise
# between pandas versions) - 1 ms.
_FREQ_TOLERANCE = pd.Timedelta("1ms")


@dataclass
class History:
    """Validated, chronologically ordered history window."""

    dataset: str
    features: List[str]
    timestamps: pd.DatetimeIndex
    values: np.ndarray  # (sequence_length, n_features), feature order
    source: str = "explicit"
    extra: Dict[str, Any] = field(default_factory=dict)


def _normalise_timestamps(raw: Sequence[Any], field_name: str = "timestamps") -> pd.DatetimeIndex:
    try:
        parsed = pd.to_datetime(list(raw), errors="coerce", utc=True)
    except (TypeError, ValueError) as exc:
        raise InvalidInput(f"'{field_name}' must contain ISO-8601 timestamps: {exc}") from exc
    if parsed.isna().any():
        bad = [str(raw[i]) for i, isna in enumerate(parsed.isna()) if isna][:5]
        raise InvalidInput(f"Unparseable timestamps in '{field_name}': {bad}")
    return pd.DatetimeIndex(parsed)


def check_timeline(timestamps: pd.DatetimeIndex, step_minutes: float, sequence_length: int,
                   *, allow_subset_step: bool = False) -> pd.DatetimeIndex:
    """Enforce strictly increasing timestamps at the model's native step."""
    if len(timestamps) != sequence_length:
        raise InvalidInput(
            f"Expected exactly {sequence_length} history rows for this model, got {len(timestamps)}.",
            details={"expected_rows": sequence_length, "received_rows": len(timestamps)},
        )
    ts = timestamps
    if ts.duplicated().any():
        dupes = ts[ts.duplicated()].unique()[:5]
        raise InvalidInput(
            "Duplicate timestamps in history (each instant must appear once).",
            details={"duplicates": [t.isoformat() for t in dupes]},
        )
    diffs = pd.Series(ts).diff().dropna()
    if (diffs <= pd.Timedelta(0)).any():
        position = int(np.flatnonzero((diffs <= pd.Timedelta(0)).to_numpy())[0]) + 1
        raise InvalidInput(
            "Timestamps must be strictly increasing.",
            details={"first_violation_at_row": position, "timestamp": ts[position].isoformat()},
        )
    step = pd.Timedelta(minutes=float(step_minutes))
    if allow_subset_step:
        bad = diffs[diffs > step + pd.Timedelta("1h")].index
        if len(bad):
            raise InvalidInput(
                "History contains gaps larger than the dataset resolution.",
                details={"step_minutes": float(step_minutes), "rows_at": [int(i) for i in bad[:5]]},
            )
        return ts
    off = diffs[(diffs - step).abs() > _FREQ_TOLERANCE]
    if len(off):
        first = int(off.index[0])
        gap = off.iloc[0]
        hint = (
            " A 1-hour gap usually means a daylight-saving spring-forward: provide wall-clock "
            "values on a continuous hourly axis or let the service use the reference series."
            if pd.Timedelta(minutes=float(step_minutes)) == pd.Timedelta("1h")
            else ""
        )
        extra = {}
        if gap > step:
            missing = ts[first - 1] + (ts[first] - ts[first - 1]) // step * step
            extra = {"missing_timestamp": missing.isoformat()}
        raise InvalidInput(
            f"History frequency must be exactly {step.total_seconds() / 60:g} min "
            f"(row {first} follows row {first - 1} by {gap.total_seconds() / 60:g} min).{hint}",
            details={"expected_step_minutes": float(step_minutes), "row": first, **extra},
        )
    return ts


def validate_values(values: np.ndarray, features: Sequence[str]) -> np.ndarray:
    arr = np.asarray(values, dtype=np.float64)
    if arr.ndim != 2 or arr.shape[1] != len(features):
        raise InvalidInput(
            f"Feature matrix must be 2-D with {len(features)} columns, got shape {list(arr.shape)}.",
            details={"expected_features": list(features)},
        )
    if not np.isfinite(arr).all():
        bad_rows = np.flatnonzero(~np.isfinite(arr).all(axis=1))[:5]
        bad_cols = np.flatnonzero(~np.isfinite(arr).all(axis=0))
        raise InvalidInput(
            "History contains NaN or infinite values; the service never imputes silently.",
            details={"rows": [int(r) for r in bad_rows],
                     "features": [features[c] for c in bad_cols]},
        )
    return arr


def check_feature_order(features: Sequence[str], expected: Sequence[str]) -> None:
    """Reject any feature list that is not the model's exact ordered contract."""
    got = [str(f) for f in features]
    exp = [str(f) for f in expected]
    if got == exp:
        return
    same_set = sorted(got) == sorted(exp)
    raise InvalidInput(
        "Feature names/order do not match the model contract"
        + (" (the same features were supplied in a different order)." if same_set else "."),
        details={"received": got, "expected": exp, "same_set_different_order": same_set},
    )


def history_from_rows(feature_names: Sequence[str], rows: Sequence[Mapping[str, Any]]) -> tuple[List[Any], np.ndarray]:
    """Convert ``[{timestamp, features:{...}}, ...]`` into (timestamps, matrix)."""
    timestamps: List[Any] = []
    matrix: List[List[float]] = []
    for index, row in enumerate(rows):
        if not isinstance(row, Mapping):
            raise InvalidInput(f"history[{index}] must be an object with 'timestamp' and 'features'.")
        if "timestamp" not in row or "features" not in row:
            raise InvalidInput(f"history[{index}] must contain 'timestamp' and 'features'.")
        feat_row = row["features"]
        if not isinstance(feat_row, Mapping):
            raise InvalidInput(f"history[{index}].features must be an object {{feature_name: value}}.")
        missing = [name for name in feature_names if name not in feat_row]
        extra = [name for name in feat_row if name not in feature_names]
        if missing or extra:
            raise InvalidInput(
                f"history[{index}].features does not match the model features.",
                details={"missing": missing, "unexpected": extra, "expected": list(feature_names)},
            )
        timestamps.append(row["timestamp"])
        try:
            matrix.append([float(feat_row[name]) for name in feature_names])
        except (TypeError, ValueError) as exc:
            raise InvalidInput(f"history[{index}] contains a non-numeric feature value: {exc}") from exc
    if not matrix:
        raise InvalidInput("History is empty.")
    return timestamps, np.asarray(matrix, dtype=np.float64)


def history_from_arrays(feature_names: Sequence[str], timestamps: Sequence[Any],
                        values: Sequence[Sequence[Any]]) -> tuple[List[Any], np.ndarray]:
    matrix = np.asarray(values, dtype=np.float64) if len(values) else np.empty((0, len(feature_names)))
    return list(timestamps), matrix


def build_history(dataset: str, timestamps: Sequence[Any], values: np.ndarray,
                  feature_names: Sequence[str], step_minutes: float, sequence_length: int,
                  *, source: str = "explicit") -> History:
    """Validate an explicit/predicted window against the model contract.

    ``feature_names`` must already be the registry order (the API layer checks
    the client's names against it before re-ordering the matrix).
    """
    arr = validate_values(values, feature_names)
    ts = _normalise_timestamps(timestamps)
    ts = check_timeline(ts, step_minutes, sequence_length)
    return History(dataset=dataset, features=list(feature_names), timestamps=ts, values=arr, source=source)


def scale(values: np.ndarray, mean: Sequence[float], scale_: Sequence[float]) -> np.ndarray:
    """``(x - mean) / scale`` exactly as ``TimeSeriesScaler.transform``."""
    mean_arr = np.asarray(mean, dtype=np.float64)
    scale_arr = np.asarray(scale_, dtype=np.float64)
    if mean_arr.shape != scale_arr.shape or mean_arr.shape[0] != values.shape[1]:
        raise InvalidInput(
            "Scaler statistics do not match the feature count of the model contract.",
            details={"mean_len": int(mean_arr.size), "scale_len": int(scale_arr.size),
                     "features": int(values.shape[1])},
        )
    if (scale_arr == 0).any() or not np.isfinite(scale_arr).all():
        raise InvalidInput("Scaler statistics contain zero or non-finite scales.")
    return np.asarray((np.asarray(values, dtype=np.float64) - mean_arr) / scale_arr, dtype=np.float32)


def rescale_target(value: float, mean: Sequence[float], scale_: Sequence[float], target_index: int = 0) -> float:
    out = float(value) * float(scale_[target_index]) + float(mean[target_index])
    if not math.isfinite(out):
        raise InvalidInput("The model produced a non-finite prediction; check the inputs.")
    return out


def forecast_timestamp(last_timestamp: pd.Timestamp, step_minutes: float) -> pd.Timestamp:
    return last_timestamp + pd.Timedelta(minutes=float(step_minutes))
