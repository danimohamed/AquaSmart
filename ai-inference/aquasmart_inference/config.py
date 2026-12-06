"""Runtime settings (environment variables, sane defaults, no secrets).

All settings are read once per :func:`settings` call and cached. Every value is
overridable through an ``AQUASMART_*`` environment variable so the same image
runs locally, in Docker and in CI.
"""
from __future__ import annotations

import os
from dataclasses import dataclass, field
from functools import lru_cache
from pathlib import Path

from . import __version__

SERVICE_DIR = Path(__file__).resolve().parent.parent


def _default_research_root() -> Path:
    """The AquaSmart_DL research project, sibling of this application.

    Layout: ``<parent>/AquaSmart/ai-inference/aquasmart_inference/config.py``
    -> ``SERVICE_DIR`` is ``<parent>/AquaSmart/ai-inference`` and the sibling
    research project is ``SERVICE_DIR.parent.parent / "AquaSmart_DL"``.

    Runtime inference never needs the research code (numpy artifacts + the
    reference series are self-contained here); the root is only used by the
    optional tools that rebuild artifacts or verify equivalence, and by the
    best-effort enrichment of the dataset descriptors. ``AQUASMART_PROJECT_ROOT``
    overrides it; if the sibling project is absent the value is simply a path
    that does not exist, and every consumer falls back to its built-in data.
    """
    return SERVICE_DIR.parent.parent / "AquaSmart_DL"


DEFAULT_PROJECT_ROOT = _default_research_root()


def _env_path(name: str, default: Path) -> Path:
    raw = os.environ.get(name)
    return Path(raw).expanduser().resolve() if raw else default.resolve()


def _env_bool(name: str, default: bool) -> bool:
    raw = os.environ.get(name)
    if raw is None or raw == "":
        return default
    return raw.strip().lower() in {"1", "true", "yes", "on"}


def _env_float(name: str, default: float) -> float:
    raw = os.environ.get(name)
    if raw is None or raw == "":
        return default
    return float(raw)


def _env_int(name: str, default: int) -> int:
    raw = os.environ.get(name)
    if raw is None or raw == "":
        return default
    return int(raw)


@dataclass(frozen=True)
class Settings:
    project_root: Path
    artifact_dir: Path
    registry_path: Path
    reference_dir: Path
    live_cache_dir: Path
    allow_online_data: bool
    request_timeout_s: float
    live_usgs_timeout_s: float
    live_cache_ttl_minutes: float
    torch_threads: int
    version: str = field(default=__version__)

    @property
    def live_cache_ttl_s(self) -> float:
        return self.live_cache_ttl_minutes * 60.0

    @property
    def models_dir(self) -> Path:
        return self.artifact_dir / "models"

    @property
    def train_stats_path(self) -> Path:
        return self.artifact_dir / "train_stats.json"

    @property
    def equivalence_report_path(self) -> Path:
        return self.artifact_dir / "equivalence_report.json"


@lru_cache(maxsize=1)
def settings() -> Settings:
    project_root = _env_path("AQUASMART_PROJECT_ROOT", DEFAULT_PROJECT_ROOT)
    artifact_dir = _env_path("AQUASMART_ARTIFACT_DIR", SERVICE_DIR / "artifacts")
    registry_path = _env_path("AQUASMART_REGISTRY_PATH", artifact_dir / "registry.json")
    reference_dir = _env_path("AQUASMART_REFERENCE_DIR", SERVICE_DIR / "reference")
    torch_threads = _env_int("AQUASMART_TORCH_THREADS", 1)
    if torch_threads > 0:  # numpy/BLAS honour these; 1 is fastest for our small matrices
        for var in ("OMP_NUM_THREADS", "OPENBLAS_NUM_THREADS", "MKL_NUM_THREADS"):
            os.environ.setdefault(var, str(torch_threads))
    return Settings(
        project_root=project_root,
        artifact_dir=artifact_dir,
        registry_path=registry_path,
        reference_dir=reference_dir,
        live_cache_dir=_env_path("AQUASMART_LIVE_CACHE_DIR", SERVICE_DIR / "cache"),
        allow_online_data=_env_bool("AQUASMART_ALLOW_ONLINE_DATA", True),
        # Budget for the slowest legitimate request: a cold `live` prediction waits
        # for one upstream NWIS response (AQUASMART_LIVE_TIMEOUT_S, default 20 s).
        request_timeout_s=_env_float("AQUASMART_REQUEST_TIMEOUT_S", 120.0),
        live_usgs_timeout_s=_env_float("AQUASMART_LIVE_TIMEOUT_S", 20.0),
        live_cache_ttl_minutes=_env_float("AQUASMART_LIVE_CACHE_TTL_MINUTES", 720.0),
        torch_threads=torch_threads,
    )


def reset_settings_cache() -> None:
    """Clear the cache (used by tests that change the environment)."""
    settings.cache_clear()
