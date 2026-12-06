"""Test bootstrap: make ``aquasmart_inference`` importable and point the
service at the checked-in artifacts (never at a developer's overrides)."""
from __future__ import annotations

import os
import sys
from pathlib import Path

SERVICE_DIR = Path(__file__).resolve().parent.parent
if str(SERVICE_DIR) not in sys.path:
    sys.path.insert(0, str(SERVICE_DIR))

# The research project lives next to the application (AquaSmart_DL/); only the
# tests that compare against the research pipeline need it.
PROJECT_ROOT = SERVICE_DIR.parent.parent / "AquaSmart_DL"
ARTIFACT_DIR = SERVICE_DIR / "artifacts"
REFERENCE_DIR = SERVICE_DIR / "reference"

os.environ.setdefault("AQUASMART_PROJECT_ROOT", str(PROJECT_ROOT))
if not PROJECT_ROOT.is_dir():
    # Standalone checkout of the application: the research-dependent tests skip.
    print(f"[conftest] AquaSmart_DL research project not found at {PROJECT_ROOT}; "
          "research integration tests will be skipped", file=sys.stderr)
os.environ["AQUASMART_ARTIFACT_DIR"] = str(ARTIFACT_DIR)
os.environ["AQUASMART_REFERENCE_DIR"] = str(REFERENCE_DIR)
os.environ.pop("AQUASMART_REGISTRY_PATH", None)
# Hermetic by default: no test touches the network; live-data tests are opt-in.
os.environ.setdefault("AQUASMART_ALLOW_ONLINE_DATA", "false")
# Per-test, fresh temp cache directory (see ``live_cache``): never touch the
# developer's cache and guarantee an empty cache at the start of each test.
os.environ["AQUASMART_LIVE_CACHE_DIR"] = str(SERVICE_DIR / ".pytest_live_cache")

import pytest  # noqa: E402

from aquasmart_inference.config import reset_settings_cache  # noqa: E402

reset_settings_cache()

ARTIFACTS_READY = (ARTIFACT_DIR / "registry.json").exists() and any((ARTIFACT_DIR / "models").glob("*.npz"))
REFERENCE_READY = len(list(REFERENCE_DIR.glob("*.parquet"))) >= 3

requires_artifacts = pytest.mark.skipif(
    not ARTIFACTS_READY,
    reason="artifacts missing: run `python scripts/build_registry.py` once",
)
requires_reference = pytest.mark.skipif(
    not REFERENCE_READY,
    reason="reference parquet missing: run `python -m aquasmart_inference.build_reference` once",
)


@pytest.fixture(scope="session")
def client():
    from fastapi.testclient import TestClient

    from aquasmart_inference.main import create_app
    from aquasmart_inference.service import InferenceService

    app = create_app(InferenceService())
    with TestClient(app) as test_client:
        yield test_client


@pytest.fixture(scope="session")
def service():
    from aquasmart_inference.service import InferenceService

    return InferenceService()


@pytest.fixture(scope="session")
def reference():
    from aquasmart_inference import reference_data

    return {name: reference_data.load_reference(name) for name in ("jena", "usgs", "instructor")}


@pytest.fixture
def live_cache(tmp_path, monkeypatch):
    """Isolate the live cache: empty directory, no TTL surprises, online allowed.

    The USGS fetch itself is always mocked in these tests (``no_network``), so
    nothing goes to the real internet.
    """
    from aquasmart_inference import config

    for name, value in (
        ("AQUASMART_LIVE_CACHE_DIR", str(tmp_path / "live_cache")),
        ("AQUASMART_ALLOW_ONLINE_DATA", "true"),
        ("AQUASMART_LIVE_CACHE_TTL_MINUTES", "720"),
        ("AQUASMART_LIVE_TIMEOUT_S", "1"),
    ):
        monkeypatch.setenv(name, value)
    config.reset_settings_cache()
    yield tmp_path / "live_cache"
    config.reset_settings_cache()


@pytest.fixture(autouse=True)
def no_network(monkeypatch):
    """Fail loudly if a test attempts a real HTTP call."""
    from aquasmart_inference import live_data

    def _blocked(url, *_args, **_kwargs):
        raise AssertionError(f"unit tests must not use the network (attempted {url})")

    monkeypatch.setattr(live_data, "http_fetch_text", _blocked)
    yield
