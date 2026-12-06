"""Synchronise the runtime inference artifacts with the AquaSmart_DL research project.

The application owns a **self-contained runtime copy** of everything inference
needs (``artifacts/registry.json``, ``artifacts/models/*.npz``,
``artifacts/train_stats.json``, the equivalence report and the researched
reference series in ``reference/``). The authoritative scientific artifacts stay
in the research project (``../AquaSmart_DL``): checkpoints, metrics and raw
data are produced there and are never edited here.

This tool is the *only* link between the two projects. It is used in three ways:

``export``  rebuild the runtime copy from the research project
            (torch + research code required), then forget the research paths;
``verify``  recompute SHA-256 of every runtime file and compare it with the
            manifest written by ``export`` (no research project needed) — this
            is what CI, the Docker image and the tests run;
``check``   verify *and* re-hash the research-side sources (checkpoints, raw
            data, reference provenance) to prove the runtime copy still
            descends from the artifacts currently in ``AquaSmart_DL``.

Usage (from the AquaSmart project root)::

    python -m scripts.sync_artifacts verify
    python -m scripts.sync_artifacts check  [--research-root ../AquaSmart_DL]
    python -m scripts.sync_artifacts export [--research-root ../AquaSmart_DL] [--build]

Exit codes: 0 success, 1 integrity mismatch, 2 misuse / missing project.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Tuple

SERVICE_DIR = Path(__file__).resolve().parent.parent
if str(SERVICE_DIR) not in sys.path:
    sys.path.insert(0, str(SERVICE_DIR))

APP_ROOT = SERVICE_DIR.parent                      # ...\AquaSmart
DEFAULT_RESEARCH_ROOT = APP_ROOT.parent / "AquaSmart_DL"
MANIFEST_NAME = "artifacts_manifest.json"

# Runtime payload: what ai-inference needs to serve, and nothing else.
ARTIFACT_FILES = ("registry.json", "train_stats.json", "equivalence_report.json")
MODEL_GLOB = "models/*.npz"
REFERENCE_GLOB = "reference/*"

# Identifies the runtime payload layout; bump when the set above changes.
MANIFEST_VERSION = 1


# --------------------------------------------------------------------------- utils
def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with open(path, "rb") as handle:
        for chunk in iter(lambda: handle.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _rel(path: Path, root: Path) -> str:
    return path.relative_to(root).as_posix()


def runtime_files(service_dir: Path) -> List[Path]:
    """Every file of the runtime payload, sorted, relative to the service dir."""
    files: List[Path] = [service_dir / "artifacts" / name for name in ARTIFACT_FILES]
    files += sorted((service_dir / "artifacts").glob(MODEL_GLOB))
    files += sorted((service_dir / "reference").glob(REFERENCE_GLOB))
    return [f for f in files if f.is_file()]


def research_root_arg(value: Optional[str]) -> Path:
    root = Path(value).expanduser() if value else DEFAULT_RESEARCH_ROOT
    if not root.is_absolute():
        # Relative overrides resolve against the project root (the parent of the
        # service folder), which is where the documented commands are run from.
        root = APP_ROOT / root
    root = root.resolve()
    if not (root / "src").is_dir():
        raise SystemExit(
            f"error: the AquaSmart_DL research project was not found at {root}.\n"
            "       Pass --research-root <path> or set AQUASMART_PROJECT_ROOT."
        )
    return root


# --------------------------------------------------------------------------- verify
def verify(service_dir: Path = SERVICE_DIR) -> Tuple[bool, List[str]]:
    """Check the runtime payload against the manifest. Returns (ok, problems)."""
    problems: List[str] = []
    manifest_path = service_dir / MANIFEST_NAME
    if not manifest_path.exists():
        return False, [f"missing manifest {manifest_path.name}; run `python -m scripts.sync_artifacts export`"]
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    declared: Dict[str, str] = manifest.get("files", {})

    on_disk = {_rel(p, service_dir): p for p in runtime_files(service_dir)}
    for rel, expected in declared.items():
        path = on_disk.get(rel)
        if path is None:
            problems.append(f"missing runtime file: {rel}")
            continue
        actual = sha256_file(path)
        if actual != expected:
            problems.append(f"checksum mismatch: {rel} (expected {expected[:12]}…, found {actual[:12]}…)")
    for rel in sorted(set(on_disk) - set(declared)):
        problems.append(f"unexpected runtime file (not in the manifest): {rel}")

    # The registry must point at artifacts that are actually present.
    registry = service_dir / "artifacts" / "registry.json"
    if registry.exists():
        payload = json.loads(registry.read_text(encoding="utf-8"))
        for entry in payload.get("entries", []):
            artifact = entry.get("artifact")
            if artifact and not (service_dir / "artifacts" / artifact).is_file():
                problems.append(f"registry entry {entry.get('id')} references a missing artifact: {artifact}")
            recorded = entry.get("artifact_sha256")
            if artifact and recorded:
                path = service_dir / "artifacts" / artifact
                if path.is_file() and sha256_file(path) != recorded:
                    problems.append(f"artifact checksum differs from the registry: {artifact}")
    return not problems, problems


# --------------------------------------------------------------------------- check
def research_sources(manifest: Dict[str, Any], research_root: Path) -> List[Path]:
    """Research-side files a runtime copy descends from."""
    paths: List[Path] = []
    registry = SERVICE_DIR / "artifacts" / "registry.json"
    if registry.exists():
        payload = json.loads(registry.read_text(encoding="utf-8"))
        for entry in payload.get("entries", []):
            declared = entry.get("checkpoint_path")
            if declared:
                paths.append(research_root / declared)
    for meta in sorted((SERVICE_DIR / "reference").glob("*.meta.json")):
        provenance = json.loads(meta.read_text(encoding="utf-8")).get("provenance", {})
        declared = provenance.get("source_file")
        if declared:
            paths.append(research_root / declared)
    return paths


def check(manifest: Dict[str, Any], research_root: Path) -> List[str]:
    """Research-side hashes must match the ones recorded in the runtime copy."""
    problems: List[str] = []
    recorded: Dict[str, str] = manifest.get("research_sources", {})
    for path in research_sources(manifest, research_root):
        rel = _rel(path, research_root) if path.is_relative_to(research_root) else str(path)
        expected = recorded.get(rel)
        if expected is None:
            problems.append(f"research file not covered by the manifest: {rel}")
            continue
        if not path.is_file():
            problems.append(f"research file missing: {rel}")
            continue
        actual = sha256_file(path)
        if actual != expected:
            problems.append(f"research file changed since the last export: {rel}")
    return problems


# --------------------------------------------------------------------------- export
def _run(command: List[str], cwd: Path) -> None:
    print(f"[sync] $ {' '.join(command)}")
    result = subprocess.run(command, cwd=cwd)
    if result.returncode != 0:
        raise SystemExit(f"error: command failed ({result.returncode}): {' '.join(command)}")


def export(research_root: Path, *, rebuild: bool, keep_reference: bool = True) -> Dict[str, Any]:
    """Rebuild (or just re-hash) the runtime payload from the research project.

    ``rebuild`` is all-or-nothing on purpose: the reference builder writes each
    dataset together with its ``*.meta.json`` provenance, so half-rebuilt
    snapshots must never be left behind.
    """
    reference = SERVICE_DIR / "reference"
    if rebuild and not keep_reference:
        for name in ("instructor", "usgs", "jena"):
            for suffix in (".parquet", ".meta.json"):
                (reference / f"{name}{suffix}").unlink(missing_ok=True)

    env_backup = os.environ.get("AQUASMART_PROJECT_ROOT")
    os.environ["AQUASMART_PROJECT_ROOT"] = str(research_root)
    try:
        if rebuild:
            _run([sys.executable, "-m", "scripts.build_registry"], cwd=SERVICE_DIR)
            if not keep_reference:
                _run([sys.executable, "-m", "aquasmart_inference.build_reference"], cwd=SERVICE_DIR)
    finally:
        if env_backup is None:
            os.environ.pop("AQUASMART_PROJECT_ROOT", None)
        else:
            os.environ["AQUASMART_PROJECT_ROOT"] = env_backup

    strip_research_paths(research_root)
    manifest = write_manifest(research_root)
    return manifest


def strip_research_paths(research_root: Path) -> None:
    """Rewrite absolute research paths recorded by the build tools.

    ``build_registry`` stores the checkpoint path relative to the research root
    (fine) but the reference builder may embed absolute paths on some platforms;
    anything under the research root is normalised to ``<research>/...`` so the
    runtime copy never depends on where the sibling project lives.
    """
    registry = SERVICE_DIR / "artifacts" / "registry.json"
    if not registry.exists():
        return
    payload = json.loads(registry.read_text(encoding="utf-8"))
    changed = False
    for entry in payload.get("entries", []):
        for key in ("checkpoint_path", "artifact_location_source"):
            value = entry.get(key)
            if isinstance(value, str) and str(research_root) in value:
                entry[key] = value.replace(str(research_root), "<AquaSmart_DL>").replace("\\", "/")
                changed = True
    sources = payload.get("sources")
    if isinstance(sources, dict):
        for key, value in list(sources.items()):
            if isinstance(value, str) and str(research_root) in value:
                sources[key] = value.replace(str(research_root), "<AquaSmart_DL>").replace("\\", "/")
                changed = True
    if changed:
        registry.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def write_manifest(research_root: Path) -> Dict[str, Any]:
    files = {_rel(p, SERVICE_DIR): sha256_file(p) for p in runtime_files(SERVICE_DIR)}
    sources: Dict[str, str] = {}
    for path in research_sources({}, research_root):
        if path.is_file() and path.is_relative_to(research_root):
            sources[_rel(path, research_root)] = sha256_file(path)
    registry_path = SERVICE_DIR / "artifacts" / "registry.json"
    registry = json.loads(registry_path.read_text(encoding="utf-8")) if registry_path.exists() else {}
    manifest = {
        "manifest_version": MANIFEST_VERSION,
        "generated_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "registry_version": registry.get("registry_version"),
        "registry_generated_at": registry.get("generated_at"),
        "research_root": research_root.name,
        "models": len(registry.get("entries", [])),
        "files": dict(sorted(files.items())),
        "research_sources": dict(sorted(sources.items())),
        "note": (
            "SHA-256 of every runtime inference file. Verify with "
            "`python -m scripts.sync_artifacts verify` (runtime only) or "
            "`check` (also re-hashes the AquaSmart_DL sources)."
        ),
    }
    (SERVICE_DIR / MANIFEST_NAME).write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return manifest


# --------------------------------------------------------------------------- cli
def _print_report(title: str, problems: Iterable[str], ok_message: str) -> int:
    problems = list(problems)
    if problems:
        print(f"[sync] {title}: FAILED ({len(problems)} problem(s))", file=sys.stderr)
        for problem in problems:
            print(f"  - {problem}", file=sys.stderr)
        return 1
    print(f"[sync] {title}: {ok_message}")
    return 0


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Keep the runtime artifacts in sync with AquaSmart_DL.")
    sub = parser.add_subparsers(dest="command", required=True)

    sub.add_parser("verify", help="check the runtime copy against the manifest (no research project needed)")

    p_check = sub.add_parser("check", help="verify the runtime copy and the research-side sources")
    p_check.add_argument("--research-root", default=None)

    p_export = sub.add_parser("export", help="regenerate the runtime copy from AquaSmart_DL")
    p_export.add_argument("--research-root", default=None)
    p_export.add_argument("--build", action="store_true",
                          help="rebuild registry + reference from the research checkpoints (needs torch)")
    p_export.add_argument("--keep-reference", action="store_true",
                          help="with --build, keep the existing reference snapshots and only rebuild the registry")

    args = parser.parse_args(argv)

    if args.command == "verify":
        ok, problems = verify()
        return _print_report("runtime verify", problems,
                             f"{len(json.loads((SERVICE_DIR / MANIFEST_NAME).read_text(encoding='utf-8'))['files'])} files match the manifest")

    if args.command == "check":
        root = research_root_arg(args.research_root)
        ok, problems = verify()
        manifest = json.loads((SERVICE_DIR / MANIFEST_NAME).read_text(encoding="utf-8")) if ok else {}
        if ok:
            problems += check(manifest, root)
        return _print_report("runtime + research check", problems,
                             f"runtime copy matches both the manifest and {root.name}")

    root = research_root_arg(args.research_root)
    manifest = export(root, rebuild=args.build, keep_reference=args.keep_reference)
    ok, problems = verify()
    problems += check(manifest, root)
    return _print_report("export", problems,
                         f"{manifest['models']} models, {len(manifest['files'])} runtime files, "
                         f"{len(manifest['research_sources'])} research sources verified")


if __name__ == "__main__":
    raise SystemExit(main())
