"""Deployment-ready reference series (native resolution, causally cleaned).

The service must not depend on the huge raw files at runtime. This module
materialises one ``.parquet`` + ``.meta.json`` per dataset under
``AQUASMART_REFERENCE_DIR`` with the **exact** values the research pipeline
saw at prediction time:

* **usgs** - ``data/raw/usgs/usgs_01646500_daily.csv`` -> ``ffill().dropna()``
  (``src/data/registry.load_usgs``). The extract has no gaps before
  2019-09-30; afterwards the drivers stop being reported, so the research
  loader trims those trailing rows (the series therefore ends 2019-09-30, the
  last date used by training and evaluation).
* **instructor** - the KIT/Siemens file processed by
  ``src/data/instructor._zenodo_frame`` (DST duplicates averaged, causal fills,
  causal 2016-profile imputation of the June-2017 gap). Note that the *global*
  forward fill used by ``load_instructor`` is deliberately **not** applied: it
  would fabricate the spring-forward missing hours from future values, and the
  service rejects DST gaps instead of inventing data.
* **jena** - ``data/processed/jena_hourly_processed.parquet`` without the
  ``partition`` column (falls back to ``load_dataset(cfg, 'jena')`` which
  downloads the official archive).

Every file records provenance (source, rows, start/end, feature order, units,
sha256) in the companion meta JSON.
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import sys
from pathlib import Path
from typing import Any, Dict, Tuple

import numpy as np
import pandas as pd

from . import config, features as feat
from .errors import OnlineDataDisabled, ReferenceUnavailable
from .utils import sha256_feature_matrix, sha256_file

REFERENCE_VERSION = 1

# 10-minute Jena series as returned by ``load_raw`` (before cleaning), captured
# so the reference can always be rebuilt without re-downloading the archive.
JENA_10MIN_SNAPSHOT = "jena_10min_research_loader.parquet"


class RawDataUnavailable(ReferenceUnavailable):
    code = "raw_data_unavailable"


def _reference_dir() -> Path:
    return config.settings().reference_dir


def reference_path(dataset: str) -> Path:
    return _reference_dir() / f"{dataset}.parquet"


def reference_meta_path(dataset: str) -> Path:
    return _reference_dir() / f"{dataset}.meta.json"


def _require_project_root() -> Path:
    settings = config.settings()
    if not (settings.project_root / "src").is_dir():
        raise RawDataUnavailable(
            f"AquaSmart research root not found at {settings.project_root}. "
            "Set AQUASMART_PROJECT_ROOT to the repository root to (re)build reference data."
        )
    return settings.project_root


def _research_cfg() -> Dict[str, Any]:
    from .paths import import_research_module

    return import_research_module("src.utils").get_config()


# ---------------------------------------------------------------------------
# Per-dataset builders (reuse the research functions whenever possible)
# ---------------------------------------------------------------------------
def _repair_final_internal_gap(frame: pd.DataFrame) -> Tuple[pd.DataFrame, int]:
    """Reproduce ``ffill().dropna()`` (``src/data/registry.load_usgs``) exactly.

    The bundled USGS extract has no gaps before 2019-09-30 (the last date with
    every variable observed). After that date the drivers are not reported any
    more; the research loader forward-fills them and then drops the trailing
    rows, which is why the training/test series ends on 2019-09-30.

    Returns the cleaned frame and the number of *interior* rows (i.e. rows with
    a later fully-observed row) whose values were produced by the fill.
    """
    filled = frame.ffill()
    out = filled.dropna()
    last_valid_row = int(np.flatnonzero(frame.notna().all(axis=1).to_numpy())[-1]) if len(frame) else -1
    interior = frame.iloc[: last_valid_row + 1]
    repaired_rows = int(interior.isna().any(axis=1).sum()) if len(interior) else 0
    return out, repaired_rows


def build_usgs(project_root: Path, cfg: Dict[str, Any]) -> Tuple[pd.DataFrame, Dict[str, Any]]:
    usgs_cfg = cfg["datasets"]["usgs"]
    site_id = usgs_cfg["site_id"]
    path = project_root / cfg["data"]["raw_dir"] / "usgs" / f"usgs_{site_id}_daily.csv"
    if not path.exists():
        raise RawDataUnavailable(
            f"USGS raw CSV not found at {path}. Run `python scripts/run_dataset.py --dataset usgs` "
            "once with network access, or set AQUASMART_ALLOW_ONLINE_DATA=false to serve without it."
        )
    raw = pd.read_csv(path, parse_dates=["timestamp"], index_col="timestamp")
    features = feat.feature_names("usgs")
    missing = [c for c in features if c not in raw.columns]
    if missing:
        raise RawDataUnavailable(f"USGS CSV lacks columns {missing}: found {list(raw.columns)}")
    frame, filled = _repair_final_internal_gap(raw[features])
    return frame, {
        "source": "USGS NWIS daily values (RDB -> CSV)",
        "source_url": usgs_cfg.get("source_url"),
        "source_file": str(path.relative_to(project_root)).replace("\\", "/"),
        "source_sha256": sha256_file(path),
        "site_id": site_id,
        "parameters": usgs_cfg.get("parameters", {}),
        "cleaning": "ffill + dropna (src/data/registry.load_usgs); trailing unobserved dates trimmed",
        "rows_repaired_by_ffill": filled,
    }


def build_instructor(project_root: Path, cfg: Dict[str, Any]) -> Tuple[pd.DataFrame, Dict[str, Any]]:
    from .paths import import_research_module

    instructor = import_research_module("src.data.instructor")
    inst_cfg = dict(cfg["datasets"]["instructor"])
    # The raw Zenodo file is the primary source; never let the schema-adaptive
    # fallback pick one of the cleaned ``noNaN`` variants that live next to it.
    inst_cfg["filename"] = None
    inst_cfg["search_dir"] = f"{cfg['data']['raw_dir']}/instructor".replace("\\", "/")
    raw = instructor._read_any(project_root / inst_cfg["search_dir"] / inst_cfg["source_file"])
    frame, info = instructor._zenodo_frame(raw, inst_cfg)
    features = feat.feature_names("instructor")
    frame = frame[features]
    source_file = project_root / inst_cfg["search_dir"] / inst_cfg["source_file"]
    return frame, {
        "source": "Hourly Water Demand of a Mixed District (KIT / Siemens AG), Zenodo",
        "source_url": inst_cfg.get("record_url"),
        "doi": inst_cfg.get("doi"),
        "source_file": str(source_file.relative_to(project_root)).replace("\\", "/"),
        "source_sha256": sha256_file(source_file),
        "cleaning": "src/data/instructor._zenodo_frame (DST merged, causal fills, causal 2016-profile imputation); "
        "global ffill of load_instructor NOT applied so DST gaps stay visible",
        "preprocessing": info,
    }


def _jena_processed_path(project_root: Path, cfg: Dict[str, Any]) -> Path:
    return project_root / cfg["data"]["processed_dir"] / "jena_hourly_processed.parquet"


def jena_snapshot_path() -> Path:
    return Path(__file__).resolve().parent.parent / "data" / JENA_10MIN_SNAPSHOT


def build_jena(project_root: Path, cfg: Dict[str, Any], allow_online: bool) -> Tuple[pd.DataFrame, Dict[str, Any]]:
    features = feat.feature_names("jena")
    processed = _jena_processed_path(project_root, cfg)
    if processed.exists():
        try:
            frame = pd.read_parquet(processed)
        except Exception:  # noqa: BLE001 - missing parquet engine etc.
            frame = None
        if frame is not None and all(c in frame.columns for c in features):
            frame = frame.drop(columns=[c for c in ("partition",) if c in frame.columns])[features]
            source_meta = {
                "source": "processed hourly series produced by src/data/preprocessing.prepare_data",
                "source_file": str(processed.relative_to(project_root)).replace("\\", "/"),
                "source_sha256": sha256_file(processed),
                "rebuild": f"clean_series + resample_series on data/{JENA_10MIN_SNAPSHOT}",
            }
        else:
            frame = None
    else:
        frame = None
    if frame is None:
        from .paths import import_research_module

        preprocessing = import_research_module("src.data.preprocessing")
        snapshot = jena_snapshot_path()
        if snapshot.exists():
            raw = pd.read_parquet(snapshot)
            source_meta = {
                "source": f"10-min series snapshot ({JENA_10MIN_SNAPSHOT}, load_raw equivalent)",
                "source_file": f"data/{JENA_10MIN_SNAPSHOT}",
                "source_sha256": sha256_file(snapshot),
            }
        elif allow_online:
            download = import_research_module("src.data.download")
            raw = download.load_raw(cfg)
            source_meta = {
                "source": "Jena Climate archive downloaded through src/data/download.py",
                "source_url": cfg.get("data", {}).get("download_url"),
            }
        else:
            raise OnlineDataDisabled(
                "The Jena processed parquet and 10-minute snapshot are missing and "
                "AQUASMART_ALLOW_ONLINE_DATA=false: the official archive (~56 MB) cannot be downloaded."
            )
        if "partition" in raw.columns:
            raw = raw.drop(columns=["partition"])
        cleaned = preprocessing.clean_series(raw, features)
        frame = preprocessing.resample_series(cleaned, int(cfg["preprocessing"]["resample_minutes"]))
    frame = frame[features]
    return frame, {
        **source_meta,
        "source_url": cfg.get("data", {}).get("original_source"),
        "cleaning": "10-min observations aggregated to hourly means (src/data/preprocessing.resample_series)",
        "resample_minutes": cfg.get("preprocessing", {}).get("resample_minutes"),
    }


_BUILDERS = {"usgs": build_usgs, "instructor": build_instructor}


# ---------------------------------------------------------------------------
# Public helpers
# ---------------------------------------------------------------------------
def build_reference(dataset: str, allow_online: bool | None = None) -> Dict[str, Any]:
    """(Re)build ``reference/<dataset>.parquet`` and return its metadata."""
    if dataset not in _BUILDERS and dataset != "jena":
        raise KeyError(f"Unknown dataset '{dataset}'")
    settings = config.settings()
    online = settings.allow_online_data if allow_online is None else allow_online
    project_root = _require_project_root()
    cfg = _research_cfg()
    if dataset == "jena":
        frame, extra = build_jena(project_root, cfg, online)
    else:
        frame, extra = _BUILDERS[dataset](project_root, cfg)
    meta = _write_reference(dataset, frame, extra, project_root)
    _cache.clear()
    return meta


def _write_reference(dataset: str, frame: pd.DataFrame, extra: Dict[str, Any], project_root: Path) -> Dict[str, Any]:
    features = feat.feature_names(dataset)
    target = feat.target_of(dataset)
    frame = frame[features].astype(np.float64)
    frame = frame[~frame.index.duplicated(keep="first")].sort_index()
    if frame.isna().any().any():
        raise ValueError(f"{dataset}: reference frame still contains NaNs after cleaning")

    out_dir = _reference_dir()
    out_dir.mkdir(parents=True, exist_ok=True)
    path = reference_path(dataset)
    tmp = path.with_suffix(".parquet.tmp")
    frame.to_parquet(tmp, index=True, engine="pyarrow")
    tmp.replace(path)

    values = frame.to_numpy(dtype=np.float64)
    meta: Dict[str, Any] = {
        "dataset": dataset,
        "dataset_name": feat.dataset_descriptors()[dataset].name,
        "reference_version": REFERENCE_VERSION,
        "built_at": dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
        "rows": int(len(frame)),
        "start": frame.index[0].isoformat(),
        "end": frame.index[-1].isoformat(),
        "step_minutes": feat.step_minutes(dataset),
        "frequency": feat.FREQUENCY_LABELS[dataset],
        "features": features,
        "feature_units": feat.FEATURE_UNITS[dataset],
        "target": target,
        "target_unit": feat.TARGET_UNITS[dataset],
        "file": path.name,
        "file_bytes": int(path.stat().st_size),
        "values_sha256": sha256_feature_matrix(values, features),
        "provenance": extra,
    }
    meta_path = reference_meta_path(dataset)
    meta_path.write_text(json.dumps(meta, indent=2, ensure_ascii=False), encoding="utf-8")
    return meta


def read_reference_meta(dataset: str) -> Dict[str, Any] | None:
    path = reference_meta_path(dataset)
    if not path.exists():
        return None
    return json.loads(path.read_text(encoding="utf-8"))


_cache: Dict[Tuple[str, int, int], pd.DataFrame] = {}


def load_reference(dataset: str) -> pd.DataFrame:
    """Load the native reference frame (float64, feature order enforced).

    Results are memoised per (path, mtime, size) so that repeated predictions
    do not pay the parquet read; a rebuilt or replaced file is picked up
    automatically. Callers must treat the returned frame as read-only.
    """
    path = reference_path(dataset)
    if not path.exists():
        raise ReferenceUnavailable(
            f"Reference data for '{dataset}' not found at {path}. "
            f"Run `python -m aquasmart_inference.build_reference --dataset {dataset}` "
            "(requires the repository raw data)."
        )
    stat = path.stat()
    key = (str(path), int(stat.st_mtime_ns), int(stat.st_size))
    cached = _cache.get(key)
    if cached is not None:
        return cached
    frame = pd.read_parquet(path)
    features = feat.feature_names(dataset)
    missing = [c for c in features if c not in frame.columns]
    if missing:
        raise ReferenceUnavailable(f"Reference file {path} lacks columns {missing}")
    frame = frame[features].sort_index()
    for stale in [k for k in _cache if k[0] == key[0]]:
        del _cache[stale]
    _cache[key] = frame
    return frame


def reference_availability() -> Dict[str, Dict[str, Any] | None]:
    out: Dict[str, Dict[str, Any] | None] = {}
    for name in sorted(feat.dataset_names()):
        meta = read_reference_meta(name)
        if meta is not None and not reference_path(name).exists():
            meta = None
        out[name] = meta
    return out


# ---------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------
def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Build deployment reference parquet copies.")
    parser.add_argument("--dataset", nargs="*", default=None, help="datasets (default: all)")
    parser.add_argument("--no-online", action="store_true", help="forbid downloads (Jena fallback)")
    args = parser.parse_args(argv)
    datasets = args.dataset or sorted(feat.dataset_names())
    summaries = []
    for name in datasets:
        meta = build_reference(name, allow_online=False if args.no_online else None)
        summaries.append({k: meta[k] for k in ("dataset", "rows", "start", "end", "step_minutes", "file_bytes")})
        print(f"[reference] {name}: {meta['rows']} rows {meta['start']} -> {meta['end']} "
              f"({meta['file_bytes'] / 1024:.0f} KiB)")
    print(json.dumps(summaries, indent=2))
    return 0


if __name__ == "__main__":  # pragma: no cover
    sys.exit(main())
