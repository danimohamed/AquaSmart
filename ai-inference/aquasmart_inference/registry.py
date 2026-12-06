"""Model registry: discovery, lookups, and the (re)build pipeline.

The registry is the single source of truth for everything the runtime needs:
feature order, scaler statistics, architecture parameters, metrics and
reference timeline. The API never hardcodes datasets, paths or numbers.

Entry ids follow ``<name>-<dataset>-seq<seq_len>-v<major>`` (e.g.
``tcn-instructor-seq48-v1``).
"""
from __future__ import annotations

import datetime as dt
import json
import platform
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Dict, List, Mapping, Optional, Sequence

import numpy as np
import pandas as pd

from . import config, features as feat
from .errors import AmbiguousModel, ArtifactCorrupted, DatasetMismatch, InvalidInput, ModelNotFound, RegistryNotFound
from .utils import sha256_feature_matrix, sha256_file

REGISTRY_VERSION = 1
ENTRY_VERSION = "1.0.0"
DEPLOYABLE_MODELS = ("lstm", "tcn")
SEQUENCE_LENGTHS = (24, 48, 72)
TRAIN_FRACTION = 0.70  # config/config.yaml -> split.train
SCALER_REFIT_TOLERANCE = 1e-6  # max relative difference allowed by --refit-scalers


# ---------------------------------------------------------------------------
# Discovery of the research artifacts (results/)
# ---------------------------------------------------------------------------
@dataclass
class SourceLayout:
    """Where the research code stores metrics/checkpoints for a dataset."""

    dataset: str
    metrics_dir: Path
    checkpoint_dir: Path


def source_layouts(project_root: Path, cfg: Mapping[str, Any]) -> Dict[str, SourceLayout]:
    paths = cfg.get("paths", {})
    multi = project_root / paths.get("multidataset", "results/multidataset")
    layouts = {
        "jena": SourceLayout("jena", project_root / paths["metrics"], project_root / paths["checkpoints"]),
        "usgs": SourceLayout("usgs", multi / "usgs" / "metrics", multi / "usgs" / "checkpoints"),
        "instructor": SourceLayout("instructor", multi / "instructor" / "metrics",
                                   multi / "instructor" / "checkpoints"),
    }
    return layouts


def metrics_path(layout: SourceLayout, seq_len: int) -> Path:
    return layout.metrics_dir / f"results_seq{seq_len}.json"


def checkpoint_path(layout: SourceLayout, name: str, seq_len: int) -> Path:
    return layout.checkpoint_dir / f"{name}_seq{seq_len}.pt"


# ---------------------------------------------------------------------------
# Parameter extraction (grid-search runs may omit defaults)
# ---------------------------------------------------------------------------
def _network_shape_from_state_dict(state_dict: Mapping[str, np.ndarray]) -> Dict[str, Any]:
    if "lstm.weight_ih_l0" in state_dict:
        layers = [k for k in state_dict if k.startswith("lstm.weight_ih_l")]
        return {
            "family": "lstm",
            "n_features": int(state_dict["lstm.weight_ih_l0"].shape[1]),
            "hidden_size": int(state_dict["lstm.weight_hh_l0"].shape[1]),
            "num_layers": len(layers),
            "horizon": int(state_dict["head.weight"].shape[0]),
        }
    blocks = {int(k.split(".")[1]) for k in state_dict if k.startswith("network.")}
    first = state_dict["network.0.conv1.parametrizations.weight.original1"]
    return {
        "family": "tcn",
        "n_features": int(first.shape[1]),
        "n_blocks": len(blocks),
        "kernel_size": int(first.shape[2]),
        "channels": int(state_dict["head.weight"].shape[1]),
        "horizon": int(state_dict["head.weight"].shape[0]),
    }


def resolve_params(name: str, recorded: Mapping[str, Any], shape: Mapping[str, Any],
                   defaults: Mapping[str, Any]) -> Dict[str, Any]:
    """Merge recorded hyper-parameters with architecture-derived values.

    The grid-search runs occasionally persist only the non-default
    hyper-parameters (e.g. TCN without ``learning_rate``/``dropout``); the
    registry documents the effective architecture, so missing keys fall back to
    the architecture recovered from the checkpoint, then to config defaults.
    """
    if name == "lstm":
        num_layers = int(recorded.get("num_layers", shape["num_layers"]))
        return {
            "hidden_size": int(recorded.get("hidden_size", shape["hidden_size"])),
            "num_layers": num_layers,
            "dropout": float(recorded.get("dropout", defaults["lstm"]["dropout"])),
            "learning_rate": recorded.get("learning_rate"),
            "learning_rate_effective": float(recorded.get("learning_rate", defaults["lstm"]["learning_rate"])),
        }
    dilations = [int(v) for v in recorded.get("dilations", [2 ** i for i in range(shape["n_blocks"])])]
    num_channels = recorded.get("num_channels", defaults["tcn"]["num_channels"])
    channels = [int(num_channels)] * len(dilations) if isinstance(num_channels, int) else [int(c) for c in num_channels]
    return {
        "num_channels": channels,
        "kernel_size": int(recorded.get("kernel_size", shape["kernel_size"])),
        "dilations": dilations,
        "dropout": float(recorded.get("dropout", defaults["tcn"]["dropout"])),
        "learning_rate": recorded.get("learning_rate"),
        "learning_rate_effective": float(recorded.get("learning_rate", defaults["tcn"]["learning_rate"])),
    }


def architecture_description(name: str, params: Mapping[str, Any], n_features: int) -> str:
    if name == "lstm":
        return (
            f"{params['num_layers']}-layer LSTM (hidden={params['hidden_size']}, batch_first) -> "
            f"last timestep -> Linear({params['hidden_size']}, 1); input {n_features} features."
        )
    n_blocks = len(params["dilations"])
    rf = 1 + sum(2 * (params["kernel_size"] - 1) * d for d in params["dilations"])
    return (
        f"Causal dilated TCN: {n_blocks} TemporalBlocks (channels={params['num_channels']}, "
        f"kernel={params['kernel_size']}, dilations={params['dilations']}, weight_norm, residual) -> "
        f"last timestep -> Linear({params['num_channels'][-1]}, 1); receptive field {rf} steps."
    )


# ---------------------------------------------------------------------------
# Train statistics (optional extra provenance used by --refit-scalers)
# ---------------------------------------------------------------------------
def find_train_stats(layout: SourceLayout, seq_len: int, cfg: Mapping[str, Any],
                     project_root: Path, target: str) -> Optional[pd.DataFrame]:
    """Return the rows the scaler was fitted on (the TRAIN partition).

    The partitions are contiguous and chronological, so the train partition is
    the first ``split.train.n`` rows of the series the pipeline prepared:

    * ``usgs`` / ``instructor``: the bundled reference IS that series;
    * ``jena``: the hourly series processed from the 10-minute archive, whose
      training frames only spanned train+val (the 2014-08 -> 2017-01 tail is a
      separate hold-out), hence ``train.n + val.n`` head rows.
    """
    path = metrics_path(layout, seq_len)
    if not path.exists():
        return None
    dataset = layout.dataset
    payload = json.loads(path.read_text(encoding="utf-8"))
    split = payload.get("split") or {}
    if "train" not in split:
        return None
    n_train = int(split["train"]["n"])
    meta_features = list(payload.get("features") or [])
    if meta_features != feat.feature_names(dataset):
        raise ArtifactCorrupted(
            f"{path}: features {meta_features} differ from the dataset contract {feat.feature_names(dataset)}"
        )
    if dataset == "jena":
        n_used = n_train + int((split.get("val") or {}).get("n", 0))
        head = _jena_prepared_series(project_root, cfg).iloc[:n_used]
        if len(head) != n_used:
            raise ArtifactCorrupted(f"jena: series has {len(head)} rows, metrics imply {n_used}")
        return head.iloc[:n_train][list(meta_features)]
    from .reference_data import load_reference

    head = load_reference(dataset).iloc[:n_train]
    if len(head) != n_train:
        raise ArtifactCorrupted(f"{dataset}: train partition has {len(head)} rows, metrics report {n_train}")
    return head[list(meta_features)]


def _jena_prepared_series(project_root: Path, cfg: Mapping[str, Any]) -> pd.DataFrame:
    from .reference_data import jena_snapshot_path
    from .paths import import_research_module

    features = feat.feature_names("jena")
    preprocessing = import_research_module("src.data.preprocessing")
    snapshot = jena_snapshot_path()
    if snapshot.exists():
        raw = pd.read_parquet(snapshot)
    elif project_root.joinpath("data", "processed", "jena_hourly_processed.parquet").exists():
        prepared = pd.read_parquet(project_root / "data" / "processed" / "jena_hourly_processed.parquet")
        prepared = prepared.drop(columns=[c for c in ("partition",) if c in prepared.columns])[features]
        return prepared

    else:  # pragma: no cover - requires network + raw archive
        raw = import_research_module("src.data.download").load_raw(dict(cfg))
    return preprocessing.resample_series(preprocessing.clean_series(raw, features),
                                         int(cfg["preprocessing"]["resample_minutes"]))


# ---------------------------------------------------------------------------
# Registry JSON I/O
# ---------------------------------------------------------------------------
@dataclass
class Registry:
    payload: Dict[str, Any]
    path: Path

    @property
    def entries(self) -> List[Dict[str, Any]]:
        return list(self.payload.get("entries", []))

    def by_id(self) -> Dict[str, Dict[str, Any]]:
        return {entry["id"]: entry for entry in self.entries}

    def datasets(self) -> List[str]:
        return sorted({e["dataset"] for e in self.entries})

    def get(self, model_id: str) -> Dict[str, Any]:
        entry = self.by_id().get(model_id)
        if entry is None:
            raise ModelNotFound(
                f"Unknown model_id '{model_id}'.",
                details={"available": sorted(self.by_id())},
            )
        return entry

    def lookup(self, name_or_id: str, dataset: Optional[str] = None,
               sequence_length: Optional[int] = None) -> Dict[str, Any] | List[Dict[str, Any]]:
        by_id = self.by_id()
        if name_or_id in by_id:
            if dataset and dataset != by_id[name_or_id]["dataset"]:
                raise DatasetMismatch(
                    f"Model '{name_or_id}' belongs to dataset '{by_id[name_or_id]['dataset']}', not '{dataset}'."
                )
            if sequence_length and int(sequence_length) != by_id[name_or_id]["sequence_length"]:
                raise InvalidInput(
                    f"Model '{name_or_id}' has sequence_length {by_id[name_or_id]['sequence_length']}, "
                    f"not {sequence_length}."
                )
            return by_id[name_or_id]
        wanted = name_or_id.strip().lower()
        matches = [e for e in self.entries if e["name"].lower() == wanted]
        if not matches:
            # Convenience: allow "<name>-<dataset>[-seq<N>]" fragments too.
            matches = [e for e in self.entries
                       if wanted in {e["id"].lower(), f"{e['name'].lower()}-{e['dataset'].lower()}"}]
        if dataset:
            matches = [e for e in matches if e["dataset"] == dataset]
        if sequence_length:
            matches = [e for e in matches if int(e["sequence_length"]) == int(sequence_length)]
        if not matches:
            raise ModelNotFound(
                f"No model matches '{name_or_id}'"
                + (f" for dataset={dataset}" if dataset else "")
                + (f" with sequence_length={sequence_length}" if sequence_length else "")
                + ".",
                details={"available": sorted(by_id)},
            )
        if len(matches) == 1:
            return matches[0]
        raise AmbiguousModel(
            f"'{name_or_id}' matches {len(matches)} models; refine with ?dataset= and/or ?sequence_length=.",
            details={"candidates": [
                {"id": e["id"], "dataset": e["dataset"], "sequence_length": e["sequence_length"]}
                for e in matches
            ]},
        )


def load_registry(path: Path | None = None) -> Registry:
    settings = config.settings()
    registry_path = Path(path) if path is not None else settings.registry_path
    if not registry_path.exists():
        raise RegistryNotFound(
            f"Model registry not found at {registry_path}.",
            details={"hint": "run `python scripts/build_registry.py` (needs results/ artifacts)"},
        )
    try:
        payload = json.loads(registry_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise ArtifactCorrupted(f"Registry {registry_path} is not valid JSON: {exc}") from exc
    if payload.get("registry_version") != REGISTRY_VERSION:
        raise ArtifactCorrupted(
            f"Registry version {payload.get('registry_version')} is not supported "
            f"(expected {REGISTRY_VERSION})."
        )
    return Registry(payload=payload, path=registry_path)


def compact_entry(entry: Mapping[str, Any]) -> Dict[str, Any]:
    return {
        key: entry[key]
        for key in ("id", "name", "dataset", "dataset_name", "sequence_length", "forecast_horizon",
                    "target", "target_unit", "version", "metrics", "servable", "is_proxy",
                    "is_water_consumption")
        if key in entry
    }


# ---------------------------------------------------------------------------
# Build
# ---------------------------------------------------------------------------
def _dataset_provenance(dataset: str) -> Dict[str, Any]:
    from .reference_data import read_reference_meta

    meta = read_reference_meta(dataset)
    if not meta:
        return {}
    return {
        "reference_start": meta.get("start"),
        "reference_end": meta.get("end"),
        "reference_rows": meta.get("rows"),
        "reference_values_sha256": meta.get("values_sha256"),
        "raw_source": (meta.get("provenance") or {}).get("source"),
        "raw_source_sha256": (meta.get("provenance") or {}).get("source_sha256"),
    }


def _as_scalar(value: Any) -> float:
    """Metrics may be stored as lists (per-model history) - keep one scalar."""
    if isinstance(value, (list, tuple)):
        if not value:
            raise ValueError("empty metric list")
        value = value[-1]
    return float(value)


def _scalar_metrics(metrics: Mapping[str, Any]) -> Dict[str, float]:
    out: Dict[str, float] = {}
    for key in ("mae", "rmse", "r2"):
        if key in metrics and metrics[key] is not None:
            out[key] = _as_scalar(metrics[key])
    return out


def build_registry(*, project_root: Path | None = None, artifact_dir: Path | None = None,
                   refit_scalers: bool = False, log=print) -> Dict[str, Any]:
    """Rebuild ``artifacts/registry.json`` + ``artifacts/models/*.npz``.

    Requires the research artifacts (``results/``), i.e. the repository root.
    Returns the written payload; raises on scaler mismatch when refitting.
    """
    import torch  # only the offline build tool needs torch (to read the .pt files)

    from . import model_runtime
    from .paths import import_research_module
    from .reference_data import load_reference, read_reference_meta

    settings = config.settings()
    root = Path(project_root) if project_root else settings.project_root
    out_dir = Path(artifact_dir) if artifact_dir else settings.artifact_dir
    if not (root / "src").is_dir():
        raise RuntimeError(f"Research root with src/ not found at {root}")
    cfg = import_research_module("src.utils").get_config()
    defaults = {"lstm": {"dropout": float(cfg["models"]["lstm"]["dropout"]), "learning_rate": 1e-3},
                "tcn": {"dropout": float(cfg["models"]["tcn"]["dropout"]), "learning_rate": 1e-3,
                        "num_channels": 32}}
    layouts = source_layouts(root, cfg)
    models_dir = out_dir / "models"
    models_dir.mkdir(parents=True, exist_ok=True)

    entries: List[Dict[str, Any]] = []
    skipped: List[Dict[str, str]] = []
    train_stats: Dict[str, Dict[str, Any]] = {}
    reference_meta = {name: read_reference_meta(name) for name in feat.dataset_names()}

    for dataset in sorted(feat.dataset_names()):
        descriptor = feat.dataset_descriptors()[dataset]
        layout = layouts[dataset]
        timeline = reference_meta.get(dataset)
        try:
            reference_frame = load_reference(dataset)
        except Exception as exc:  # noqa: BLE001 - reference is optional for the build
            log(f"[registry] {dataset}: reference unavailable ({exc}); scaler refit disabled")
            reference_frame = None
        for seq_len in SEQUENCE_LENGTHS:
            metrics_file = metrics_path(layout, seq_len)
            if not metrics_file.exists():
                skipped.append({"dataset": dataset, "sequence_length": seq_len, "reason": "metrics missing"})
                continue
            payload = json.loads(metrics_file.read_text(encoding="utf-8"))
            features = list(payload["features"])
            if features != feat.feature_names(dataset):
                skipped.append({"dataset": dataset, "sequence_length": seq_len,
                                "reason": f"feature order mismatch: {features}"})
                continue
            scaler_info = payload.get("scaler") or {}
            mean, scale = scaler_info.get("train_mean"), scaler_info.get("train_scale")
            if not mean or not scale:
                skipped.append({"dataset": dataset, "sequence_length": seq_len, "reason": "scaler statistics missing"})
                continue
            mean = [float(v) for v in mean]
            scale = [float(v) for v in scale]

            train_frame = None
            if refit_scalers:
                train_frame = find_train_stats(layout, seq_len, cfg, root, feat.target_of(dataset))
                _assert_scaler_matches(mean, scale, train_frame, features, dataset, seq_len)
                log(f"[registry] {dataset} seq{seq_len}: refit scaler matches recorded (<{SCALER_REFIT_TOLERANCE:g})")
            if dataset not in train_stats and reference_frame is not None:
                try:
                    frame = find_train_stats(layout, seq_len, cfg, root, feat.target_of(dataset))
                    train_stats[dataset] = {
                        "rows": int(len(frame)),
                        "mean": [float(v) for v in frame.values.mean(axis=0)],
                        "scale": [float(v) for v in frame.values.std(axis=0, ddof=0)],
                        "values_sha256": sha256_feature_matrix(frame.values, features),
                    }
                except Exception as exc:  # noqa: BLE001 - optional provenance
                    log(f"[registry] {dataset}: train statistics unavailable ({exc})")

            for name in DEPLOYABLE_MODELS:
                model_info = payload.get("models", {}).get(name.upper())
                ckpt = checkpoint_path(layout, name, seq_len)
                if model_info is None or not ckpt.exists():
                    skipped.append({"dataset": dataset, "sequence_length": seq_len,
                                    "reason": f"{name}: {'params missing' if model_info is None else 'checkpoint missing'}"})
                    continue
                state = torch.load(ckpt, map_location="cpu")
                arrays = {str(k): v.detach().cpu().numpy() for k, v in state.items()}
                shape = _network_shape_from_state_dict(arrays)
                if shape["family"] != name:
                    skipped.append({"dataset": dataset, "sequence_length": seq_len,
                                    "reason": f"{name}: checkpoint holds a {shape['family']} network"})
                    continue
                if shape["n_features"] != len(features):
                    skipped.append({"dataset": dataset, "sequence_length": seq_len,
                                    "reason": f"{name}: checkpoint has {shape['n_features']} inputs, "
                                              f"contract has {len(features)}"})
                    continue
                params = resolve_params(name, model_info.get("params", {}), shape, defaults)
                model_id = f"{name}-{dataset}-seq{seq_len}-v1"
                artifact = models_dir / f"{model_id}.npz"
                meta = {"id": model_id, "source_checkpoint": str(ckpt.relative_to(root)).replace("\\", "/"),
                        "source_sha256": sha256_file(ckpt), "build_tool": "scripts/build_registry.py"}
                _write_model_artifact(artifact, arrays, shape, meta)
                rebuilt = model_runtime.load_npz_params(artifact)
                _assert_lossless(arrays, rebuilt, model_id)

                trained_at = dt.datetime.fromtimestamp(ckpt.stat().st_mtime, tz=dt.timezone.utc)
                metrics = model_info.get("metrics", {})
                entries.append({
                    "id": model_id,
                    "name": name.upper(),
                    "dataset": dataset,
                    "dataset_name": descriptor.name,
                    "dataset_kind": descriptor.kind,
                    "is_proxy": descriptor.is_proxy,
                    "is_water_consumption": descriptor.is_water_consumption,
                    "architecture": architecture_description(name, params, len(features)),
                    "params": params,
                    "sequence_length": seq_len,
                    "forecast_horizon": int(shape["horizon"]),
                    "feature_names": features,
                    "feature_units": descriptor.feature_units,
                    "target": feat.target_of(dataset),
                    "target_unit": descriptor.target_unit,
                    "frequency": descriptor.frequency,
                    "step_minutes": float(descriptor.step_minutes),
                    "scaler": {
                        "kind": scaler_info.get("kind", "standard"),
                        "mean": mean,
                        "scale": scale,
                        "source": "training-run",
                        "data_sha256": (train_stats.get(dataset) or {}).get("values_sha256"),
                        "train_rows": (train_stats.get(dataset) or {}).get("rows"),
                    },
                    "checkpoint_path": meta["source_checkpoint"],
                    "checkpoint_sha256": meta["source_sha256"],
                    "artifact": f"models/{artifact.name}",
                    "artifact_sha256": sha256_file(artifact),
                    "version": ENTRY_VERSION,
                    "metrics": _scalar_metrics(metrics),
                    "trained_at": trained_at.isoformat(timespec="seconds"),
                    "trained_with": {
                        "python": platform.python_version(),
                        "torch": torch.__version__,
                        "seed": payload.get("seed"),
                        "dataset": _dataset_provenance(dataset),
                        "inference_runtime": "numpy (artifacts stored losslessly as .npz)",
                    },
                    "servable": True,
                    "reference_timeline": {
                        "start": (timeline or {}).get("start"),
                        "end": (timeline or {}).get("end"),
                        "rows": (timeline or {}).get("rows"),
                    },
                })
                log(f"[registry] {model_id}: {len(arrays)} tensors -> {artifact.name} "
                    f"({artifact.stat().st_size / 1024:.0f} KiB)")

    payload_out = {
        "registry_version": REGISTRY_VERSION,
        "generated_at": dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
        "generator": {"tool": "scripts/build_registry.py", "python": sys.version.split()[0],
                      "refit_scalers": bool(refit_scalers)},
        "datasets": {key: desc.as_dict() for key, desc in feat.dataset_descriptors().items()},
        "train_statistics": train_stats,
        "skipped": skipped,
        "entries": entries,
    }
    out_dir.mkdir(parents=True, exist_ok=True)
    target = out_dir / "registry.json"
    target.write_text(json.dumps(payload_out, indent=2, ensure_ascii=False), encoding="utf-8")
    if train_stats:
        settings.train_stats_path.write_text(json.dumps(train_stats, indent=2), encoding="utf-8")
    # Remove stale npz artifacts that no longer belong to the registry.
    keep = {Path(e["artifact"]).name for e in entries}
    for stale in models_dir.glob("*.npz"):
        if stale.name not in keep:
            stale.unlink()
    log(f"[registry] wrote {target} with {len(entries)} servable models "
        f"({len(skipped)} skipped)")
    return payload_out


def _write_model_artifact(path: Path, arrays: Mapping[str, np.ndarray], shape: Mapping[str, Any],
                          meta: Mapping[str, Any]) -> None:
    from .model_runtime import save_npz_params

    save_npz_params(path, arrays, extra_meta={**meta, "network": dict(shape)})


def _assert_lossless(original: Mapping[str, np.ndarray], rebuilt: Mapping[str, np.ndarray],
                     model_id: str) -> None:
    if set(original) != set(rebuilt):
        raise ArtifactCorrupted(f"{model_id}: artifact keys differ from the checkpoint keys")
    for key, value in original.items():
        if not np.array_equal(value, rebuilt[key]):
            raise ArtifactCorrupted(f"{model_id}: tensor '{key}' changed when saved as npz")


def _assert_scaler_matches(mean: Sequence[float], scale: Sequence[float], frame: pd.DataFrame | None,
                           features: Sequence[str], dataset: str, seq_len: int) -> None:
    if frame is None:
        raise ArtifactCorrupted(f"{dataset}: cannot refit the scaler (train partition unavailable)")
    values = frame[list(features)].to_numpy(dtype=np.float64)
    refit_mean = values.mean(axis=0)
    refit_scale = values.std(axis=0, ddof=0)  # sklearn StandardScaler uses ddof=0
    rel_mean = np.abs((refit_mean - np.asarray(mean)) / np.where(np.abs(mean) > 0, np.abs(mean), 1.0))
    rel_scale = np.abs((refit_scale - np.asarray(scale)) / np.where(np.abs(scale) > 0, np.abs(scale), 1.0))
    worst = max(float(rel_mean.max()), float(rel_scale.max()))
    if not np.all(np.isfinite(np.concatenate([rel_mean, rel_scale]))) or worst > SCALER_REFIT_TOLERANCE:
        raise ArtifactCorrupted(
            f"{dataset} seq{seq_len}: refitted scaler differs from the recorded one "
            f"(max relative difference {worst:.3e} > {SCALER_REFIT_TOLERANCE:g}); "
            f"mean rel={rel_mean.tolist()}, scale rel={rel_scale.tolist()}"
        )
