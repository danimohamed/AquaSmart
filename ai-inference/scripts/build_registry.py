"""Build ``artifacts/registry.json`` and the lossless ``artifacts/models/*.npz``.

Usage (from ``ai-inference``):

    python scripts/build_registry.py
    python scripts/build_registry.py --refit-scalers

``--refit-scalers`` additionally recomputes the StandardScaler statistics from
the train partition of the research series and fails loudly if they differ from
the recorded ones by more than 1e-6 (relative).
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

SERVICE_DIR = Path(__file__).resolve().parent.parent
if str(SERVICE_DIR) not in sys.path:
    sys.path.insert(0, str(SERVICE_DIR))

from aquasmart_inference.registry import build_registry  # noqa: E402


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--refit-scalers", action="store_true",
                        help="recompute the scaler from the train partition and assert equality")
    parser.add_argument("--artifact-dir", type=Path, default=None,
                        help="override AQUASMART_ARTIFACT_DIR")
    args = parser.parse_args(argv)
    try:
        payload = build_registry(refit_scalers=args.refit_scalers, artifact_dir=args.artifact_dir)
    except Exception as exc:  # noqa: BLE001 - CLI boundary
        print(f"[registry] FAILED: {exc}", file=sys.stderr)
        return 1
    summary = {
        "models": len(payload["entries"]),
        "skipped": len(payload["skipped"]),
        "by_dataset": {
            ds: len([e for e in payload["entries"] if e["dataset"] == ds])
            for ds in sorted({e["dataset"] for e in payload["entries"]})
        },
    }
    print(json.dumps(summary, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
