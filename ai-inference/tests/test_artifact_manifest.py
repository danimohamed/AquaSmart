"""Integrity and isolation tests of the runtime artifact copy.

These tests encode the contract between the two projects:

* ``AquaSmart/ai-inference`` serves a **self-contained** runtime copy
  (registry, numpy models, reference series) and works without ``AquaSmart_DL``;
* every runtime file matches ``artifacts_manifest.json`` (SHA-256);
* the registry references only artifacts that exist locally and are intact;
* no runtime file embeds an absolute path of the research project.
"""
from __future__ import annotations

import json
import shutil
import subprocess
import sys
from pathlib import Path

import pytest

SERVICE_DIR = Path(__file__).resolve().parent.parent
MANIFEST = SERVICE_DIR / "artifacts_manifest.json"


@pytest.fixture(scope="module")
def manifest() -> dict:
    assert MANIFEST.is_file(), "artifacts_manifest.json is missing (run scripts.sync_artifacts export)"
    return json.loads(MANIFEST.read_text(encoding="utf-8"))


def test_manifest_covers_every_runtime_file(manifest: dict) -> None:
    sys.path.insert(0, str(SERVICE_DIR))
    from scripts.sync_artifacts import runtime_files  # noqa: PLC0415

    on_disk = {p.relative_to(SERVICE_DIR).as_posix() for p in runtime_files(SERVICE_DIR)}
    assert on_disk == set(manifest["files"])


def test_verify_command_passes() -> None:
    result = subprocess.run([sys.executable, "-m", "scripts.sync_artifacts", "verify"],
                            cwd=SERVICE_DIR, capture_output=True, text=True)
    assert result.returncode == 0, result.stderr


def test_registry_entries_reference_local_artifacts(manifest: dict) -> None:
    registry = json.loads((SERVICE_DIR / "artifacts" / "registry.json").read_text(encoding="utf-8"))
    assert len(registry["entries"]) == manifest["models"] == 18
    for entry in registry["entries"]:
        artifact = SERVICE_DIR / "artifacts" / entry["artifact"]
        assert artifact.is_file(), entry["id"]
        assert manifest["files"]["artifacts/" + entry["artifact"]] == entry["artifact_sha256"]


def test_no_runtime_file_embeds_an_absolute_research_path(manifest: dict) -> None:
    """Citations/URLs are fine; a Windows drive path (``X:\\`` or ``X:/``) is not."""
    import re

    drive_path = re.compile(r"(?<![a-z])[A-Za-z]:[\\/]", re.IGNORECASE)
    registry = json.loads((SERVICE_DIR / "artifacts" / "registry.json").read_text(encoding="utf-8"))
    match = drive_path.search(json.dumps(registry))
    assert match is None, f"absolute path in the registry: …{json.dumps(registry)[max(0, match.start() - 40):match.end() + 40]}…"
    for meta in sorted((SERVICE_DIR / "reference").glob("*.meta.json")):
        assert not drive_path.search(meta.read_text(encoding="utf-8")), meta.name
    assert manifest["research_root"] == "AquaSmart_DL"


def test_runtime_copy_serves_without_the_research_project(tmp_path: Path) -> None:
    """Copy the runtime payload alone and run one prediction from it."""
    isolated = tmp_path / "ai-inference"
    shutil.copytree(SERVICE_DIR / "aquasmart_inference", isolated / "aquasmart_inference",
                    ignore=shutil.ignore_patterns("__pycache__"))
    shutil.copytree(SERVICE_DIR / "artifacts", isolated / "artifacts")
    shutil.copytree(SERVICE_DIR / "reference", isolated / "reference")

    code = (
        "import json, sys\n"
        "from fastapi.testclient import TestClient\n"
        "from aquasmart_inference.main import app\n"
        "client = TestClient(app)\n"
        "health = client.get('/health').json()\n"
        "assert health['models_available'] == 18, health\n"
        "body = {'model_id': 'tcn-instructor-seq48-v1', 'use_reference_history': True,\n"
        "        'reference_source': 'snapshot'}\n"
        "response = client.post('/predict', json=body)\n"
        "assert response.status_code == 200, response.text\n"
        "payload = response.json()\n"
        "assert 0 < payload['prediction'][0] < 20000, payload\n"
        "print(json.dumps({'models': health['models_available'],\n"
        "                  'prediction': payload['prediction'][0]}))\n"
    )
    env = {
        "PATH": str(Path(sys.executable).parent) + ";" + str(Path(sys.executable).parent),
        "SYSTEMROOT": "C:\\Windows",
        "AQUASMART_PROJECT_ROOT": str(tmp_path / "does-not-exist"),
    }
    result = subprocess.run([sys.executable, "-c", code], cwd=isolated, capture_output=True,
                            text=True, env=env)
    assert result.returncode == 0, result.stdout + result.stderr
    assert "prediction" in result.stdout
