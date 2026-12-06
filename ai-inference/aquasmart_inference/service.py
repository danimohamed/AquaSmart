"""Prediction orchestration shared by the API and the CLIs.

Keeps HTTP concerns out of the numerical path: resolve model -> obtain a
validated window -> scale -> run the numpy network -> rescale the target.
"""
from __future__ import annotations

import datetime as dt
import time
from dataclasses import dataclass, field
from typing import Any, Dict, List, Mapping, Optional, Sequence

import numpy as np
import pandas as pd

from . import config, features as feat, live_data, preprocessing, reference_data
from .errors import DatasetMismatch, InvalidInput, ReferenceUnavailable
from .model_runtime import ModelRuntime
from .registry import Registry, compact_entry, load_registry


@dataclass
class PredictionOutcome:
    entry: Dict[str, Any]
    prediction: List[float]
    prediction_timestamps: List[str]
    latency_ms: float
    scaler_source: str
    input_checks: Dict[str, Any]
    history_used: Dict[str, Any]
    extra: Dict[str, Any] = field(default_factory=dict)

    def to_response(self) -> Dict[str, Any]:
        e = self.entry
        prediction_ts = self.prediction_timestamps
        payload = {
            "model_id": e["id"],
            "name": e["name"],
            "dataset": e["dataset"],
            "dataset_kind": e["dataset_kind"],
            "is_proxy": e.get("is_proxy"),
            "is_water_consumption": e.get("is_water_consumption"),
            "target": e["target"],
            "target_unit": e["target_unit"],
            "forecast_horizon": e["forecast_horizon"],
            "sequence_length": e["sequence_length"],
            "prediction": self.prediction,
            "prediction_timestamps": prediction_ts,
            # --- flattened history provenance (backward compatible additions) ---
            "history_source": self.history_used.get("source"),
            "history_first_timestamp": self.history_used.get("first_timestamp"),
            "history_last_timestamp": self.history_used.get("last_timestamp"),
            "forecast_timestamp": prediction_ts[0] if prediction_ts else None,
            "live_rows_added": int(self.history_used.get("live_rows_added") or 0),
            "live_cache_age_minutes": self.history_used.get("live_cache_age_minutes"),
            "latency_ms": round(self.latency_ms, 3),
            "model_version": e["version"],
            "scaler_source": self.scaler_source,
            "input_checks": self.input_checks,
            "history_used": self.history_used,
        }
        if self.history_used.get("live_warning"):
            payload["live_warning"] = self.history_used["live_warning"]
        payload.update(self.extra)
        return payload


class InferenceService:
    """Registry + numpy runtime + reference/live data, loaded lazily."""

    def __init__(self, registry: Optional[Registry] = None, runtime: Optional[ModelRuntime] = None) -> None:
        self._registry = registry
        self._runtime = runtime
        self._started = time.monotonic()

    # -- lazy resources -----------------------------------------------------
    @property
    def registry(self) -> Registry:
        if self._registry is None:
            self._registry = load_registry()
        return self._registry

    @property
    def runtime(self) -> ModelRuntime:
        if self._runtime is None:
            self._runtime = ModelRuntime(config.settings().models_dir)
        return self._runtime

    def reload(self) -> None:
        """Drop cached registry/artifacts (used by tools and tests)."""
        self._registry = None
        self._runtime = None

    @property
    def uptime_seconds(self) -> float:
        return time.monotonic() - self._started

    # -- metadata -----------------------------------------------------------
    def models(self) -> List[Dict[str, Any]]:
        return [compact_entry(e) for e in self.registry.entries]

    def model(self, model_id: str) -> Dict[str, Any]:
        return self.registry.get(model_id)

    def lookup(self, name_or_id: str, dataset: Optional[str] = None,
               sequence_length: Optional[int] = None) -> Dict[str, Any] | List[Dict[str, Any]]:
        return self.registry.lookup(name_or_id, dataset, sequence_length)

    def datasets(self) -> Dict[str, Any]:
        reference = reference_data.reference_availability()
        out = {}
        for key, desc in feat.dataset_descriptors().items():
            meta = reference.get(key)
            out[key] = {
                "name": desc.name,
                "kind": desc.kind,
                "is_proxy": desc.is_proxy,
                "is_water_consumption": desc.is_water_consumption,
                "target": desc.target,
                "target_unit": desc.target_unit,
                "frequency": desc.frequency,
                "step_minutes": desc.step_minutes,
                "features": desc.features,
                "reference_available": meta is not None,
                "reference_start": (meta or {}).get("start"),
                "reference_end": (meta or {}).get("end"),
                "live_source_available": key == "usgs",
            }
        return out

    # -- reference history --------------------------------------------------
    def reference_info(self, dataset: str) -> Dict[str, Any]:
        """Reference metadata for the frontend "system health" page."""
        if dataset not in feat.dataset_names():
            from .errors import ModelNotFound

            raise ModelNotFound(
                f"Unknown dataset '{dataset}'.",
                details={"available": feat.dataset_names()},
            )
        descriptor = feat.dataset_descriptors()[dataset]
        meta = reference_data.read_reference_meta(dataset) or {}
        age = live_data.cache_age_minutes() if dataset == "usgs" else None
        settings = config.settings()
        info: Dict[str, Any] = {
            "dataset": dataset,
            "dataset_name": descriptor.name,
            "kind": descriptor.kind,
            "is_proxy": descriptor.is_proxy,
            "is_water_consumption": descriptor.is_water_consumption,
            "target": descriptor.target,
            "target_unit": descriptor.target_unit,
            "frequency": descriptor.frequency,
            "step_minutes": descriptor.step_minutes,
            "feature_order": list(descriptor.features),
            "units": dict(descriptor.feature_units),
            "features": [{"name": name, "unit": descriptor.feature_units.get(name)}
                         for name in descriptor.features],
            "source_url": descriptor.source_url,
            "citation": descriptor.citation,
            "doi": descriptor.doi,
            "licence": descriptor.licence,
            "available": bool(meta),
            "rows": meta.get("rows"),
            "start": meta.get("start"),
            "end": meta.get("end"),
            "built_at": meta.get("built_at"),
            "values_sha256": meta.get("values_sha256"),
            "live_source": live_data.live_source_description(dataset),
            "timestamp": dt.datetime.now(dt.timezone.utc).isoformat(timespec="milliseconds"),
        }
        if dataset == "usgs":
            info["live_cache"] = {
                "age_minutes": round(age, 3) if age is not None else None,
                "max_age_minutes": settings.live_cache_ttl_minutes,
                "available": age is not None,
            }
        return info

    def reference_window(self, entry: Mapping[str, Any], before_timestamp: Optional[str],
                         reference_source: str) -> tuple[pd.DataFrame, Dict[str, Any]]:
        """Return the last ``sequence_length`` rows (snapshot, or snapshot + live USGS)."""
        dataset = entry["dataset"]
        if reference_source not in ("snapshot", "live"):
            raise InvalidInput(
                "reference_source must be 'snapshot' or 'live'.", details={"received": reference_source}
            )
        if reference_source == "live" and dataset != "usgs":
            description = live_data.live_source_description(dataset)
            raise InvalidInput(
                "No live source exists for this dataset; reference_source='live' is only supported for "
                "USGS. Use reference_source='snapshot' (the dataset is snapshot-only).",
                code="live_source_unavailable",
                details={"dataset": dataset, "reference_source": "live", "snapshot_only": True,
                         "reason": description["reason"], "live_source": description},
            )
        frame = reference_data.load_reference(dataset)
        snapshot_end = frame.index[-1]
        source_info: Dict[str, Any] = {"requested": reference_source}
        live_lookup_ms = 0.0
        if reference_source == "live":
            live_started = time.perf_counter()
            result = live_data.live_usgs_frame(frame, list(entry["feature_names"]))
            live_lookup_ms = (time.perf_counter() - live_started) * 1000.0
            frame = result.frame
            source_info.update({
                "source": result.source,
                "live_rows_added": result.rows_added,
                "live_cache_age_minutes": result.cache_age_minutes,
                "live_cache_hit": result.cache_hit,
                "live_fetched_at": result.fetched_at,
                "live_request_url": result.request_url,
            })
            if result.warning:
                source_info["live_warning"] = result.warning
        else:
            source_info["source"] = "snapshot"
            if dataset == "usgs":
                source_info["live_hint"] = "pass reference_source='live' to extend with USGS NWIS daily values"

        if before_timestamp:
            try:
                cutoff = pd.Timestamp(before_timestamp)
            except (TypeError, ValueError) as exc:
                raise InvalidInput(f"before_timestamp is not an ISO-8601 timestamp: {before_timestamp}") from exc
            if cutoff.tzinfo is not None:
                cutoff = cutoff.tz_convert("UTC").tz_localize(None)
            frame = frame.loc[frame.index < cutoff]
        seq_len = int(entry["sequence_length"])
        if len(frame) < seq_len:
            raise ReferenceUnavailable(
                f"Only {len(frame)} reference rows available for '{dataset}' before "
                f"{before_timestamp or 'the end'}; the model needs {seq_len}.",
                details={"available_rows": int(len(frame)), "required_rows": seq_len},
            )
        source_info.setdefault("live_rows_added", 0)
        source_info.setdefault("live_cache_age_minutes", None)
        source_info["snapshot_end"] = snapshot_end.isoformat()
        self._last_live_lookup_ms = live_lookup_ms
        return frame.iloc[-seq_len:], source_info

    # -- prediction ---------------------------------------------------------
    def predict_explicit(self, model_id: str, timestamps: Sequence[Any], values: np.ndarray,
                         feature_names: Sequence[str]) -> PredictionOutcome:
        entry = self.model(model_id)
        preprocessing.check_feature_order(feature_names, entry["feature_names"])
        history = preprocessing.build_history(
            dataset=entry["dataset"], timestamps=timestamps, values=values,
            feature_names=entry["feature_names"], step_minutes=entry["step_minutes"],
            sequence_length=int(entry["sequence_length"]), source="explicit",
        )
        return self._run(entry, history)

    def predict_reference(self, model_id: str, before_timestamp: Optional[str] = None,
                          reference_source: str = "snapshot",
                          expected_dataset: Optional[str] = None, extra_checks: Optional[Dict[str, Any]] = None,
                          ) -> PredictionOutcome:
        entry = self.model(model_id)
        _check_dataset(entry, expected_dataset)
        window, source_info = self.reference_window(entry, before_timestamp, reference_source)
        history = preprocessing.build_history(
            dataset=entry["dataset"],
            timestamps=list(window.index),
            values=window.to_numpy(dtype=np.float64),
            feature_names=entry["feature_names"],
            step_minutes=entry["step_minutes"],
            sequence_length=int(entry["sequence_length"]),
            source=source_info["source"],
        )
        history.extra = source_info
        extra_checks = dict(extra_checks or {})
        extra_checks["live_lookup_ms"] = round(getattr(self, "_last_live_lookup_ms", 0.0), 3)
        outcome = self._run(entry, history, extra_checks=extra_checks)
        outcome.extra = {**(outcome.extra or {}), "upstream_latency_ms": extra_checks["live_lookup_ms"]}
        return outcome

    # -- internals ----------------------------------------------------------
    def _run(self, entry: Dict[str, Any], history: preprocessing.History,
             extra_checks: Optional[Dict[str, Any]] = None) -> PredictionOutcome:
        _check_dataset(entry, history.dataset)
        scaler = entry["scaler"]
        step = float(entry["step_minutes"])
        if history.values.shape[0] != int(entry["sequence_length"]):
            raise InvalidInput(
                f"History must contain exactly {entry['sequence_length']} rows, got {history.values.shape[0]}."
            )
        request_started = time.perf_counter()
        scaled = preprocessing.scale(history.values, scaler["mean"], scaler["scale"])[None, :, :]
        forward_started = time.perf_counter()
        raw = self.runtime.predict(entry, scaled)
        prediction = [preprocessing.rescale_target(v, scaler["mean"], scaler["scale"]) for v in raw]
        latency_ms = (time.perf_counter() - forward_started) * 1000.0
        total_ms = (time.perf_counter() - request_started) * 1000.0
        forecast_ts = [preprocessing.forecast_timestamp(history.timestamps[-1], step * (i + 1))
                       for i in range(len(prediction))]
        first, last = history.timestamps[0], history.timestamps[-1]
        checks = {
            "rows": int(history.values.shape[0]),
            "features": len(history.features),
            "feature_order_verified": list(history.features) == list(entry["feature_names"]),
            "nan_or_inf": 0,
            "duplicate_timestamps": 0,
            "monotonic_increasing": True,
            "step_minutes": step,
            "expected_step_minutes": step,
            "history_start": first.isoformat(),
            "history_end": last.isoformat(),
            "forecast_timestamp": forecast_ts[0].isoformat(),
            "preprocessing_latency_ms": round(max(0.0, total_ms - latency_ms), 3),
        }
        if extra_checks:
            checks.update(extra_checks)
        history_used = {
            "source": history.source,
            "count": int(history.values.shape[0]),
            "first_timestamp": first.isoformat(),
            "last_timestamp": last.isoformat(),
        }
        if history.extra:
            history_used.update(history.extra)
            history_used["requested"] = history.extra.get("requested", history.source)
        history_used.setdefault("live_rows_added", 0)
        history_used.setdefault("live_cache_age_minutes", None)
        extra: Dict[str, Any] = {}
        ref_end = (entry.get("reference_timeline") or {}).get("end")
        if (ref_end and history.source == "snapshot" and history.extra.get("requested") in (None, "snapshot")
                and _to_naive(last) < _to_naive(pd.Timestamp(ref_end))):
            extra["note"] = (
                f"History ends {last.isoformat()} but the snapshot reference ends {ref_end}; "
                "the prediction continues from the supplied history, not from 'now'."
            )
        if history.extra.get("requested") == "live" and history.source != "snapshot":
            snapshot_end = (entry.get("reference_timeline") or {}).get("end")
            if snapshot_end and _to_naive(last) < _to_naive(pd.Timestamp(snapshot_end)):
                prefix = "Live USGS data unavailable; " if history.source == "fallback" else ""
                extra["realtime_hint"] = (
                    f"{prefix}history ends {last.isoformat()}, before the snapshot end {snapshot_end}; "
                    "the prediction continues from that history, not from 'now'."
                )
        return PredictionOutcome(
            entry=entry,
            prediction=prediction,
            prediction_timestamps=[ts.isoformat() for ts in forecast_ts],
            latency_ms=latency_ms,
            scaler_source=f"training-run ({self._scaler_digest(entry)})",
            input_checks=checks,
            history_used=history_used,
            extra=extra,
        )

    @staticmethod
    def _scaler_digest(entry: Mapping[str, Any]) -> str:
        digest = entry["scaler"].get("data_sha256") or "unknown-data"
        return f"{entry['scaler'].get('kind', 'standard')}, data {str(digest)[:12]}"


def _to_naive(value: pd.Timestamp) -> pd.Timestamp:
    ts = pd.Timestamp(value)
    return ts.tz_convert("UTC").tz_localize(None) if ts.tzinfo is not None else ts


def _check_dataset(entry: Mapping[str, Any], dataset: Optional[str]) -> None:
    """Refuse to mix a model with another dataset's window/scaler."""
    if dataset and dataset != entry["dataset"]:
        raise DatasetMismatch(
            f"Model '{entry['id']}' was trained on '{entry['dataset']}' and cannot be used with "
            f"'{dataset}' data (different features, scaler and physical meaning).",
            details={"model_dataset": entry["dataset"], "received_dataset": dataset,
                     "model_features": entry["feature_names"]},
        )


_service: Optional[InferenceService] = None


def get_service() -> InferenceService:
    global _service
    if _service is None:
        _service = InferenceService()
    return _service


def set_service(service: Optional[InferenceService]) -> None:
    """Replace the process-wide service (tests / tools)."""
    global _service
    _service = service
