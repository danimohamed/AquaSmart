"""In-process smoke test of the ASGI app (no server process needed).

Exercises health, catalog, reference-history prediction and an explicit-history
prediction, and prints a JSON summary. Exit code 0 = all probes passed.

Usage (from ``ai-inference``):

    python scripts/smoke_test.py [--model tcn-instructor-seq48-v1] [--json]
"""
from __future__ import annotations

import argparse
import json
import sys
import time
from pathlib import Path
from typing import Any, Dict

SERVICE_DIR = Path(__file__).resolve().parent.parent
if str(SERVICE_DIR) not in sys.path:
    sys.path.insert(0, str(SERVICE_DIR))


def _run(model_id: str) -> Dict[str, Any]:
    from fastapi.testclient import TestClient

    from aquasmart_inference import reference_data
    from aquasmart_inference.main import create_app

    started = time.perf_counter()
    probes: Dict[str, Any] = {}
    ok = True
    with TestClient(create_app()) as client:
        health = client.get("/health")
        probes["health"] = {"status": health.status_code, "body_status": health.json().get("status")}
        ok &= health.status_code == 200 and health.json()["status"] == "ok"

        models = client.get("/models")
        probes["models"] = {"status": models.status_code, "count": models.json().get("count")}
        ok &= models.status_code == 200 and models.json().get("count", 0) > 0

        detail = client.get(f"/models/{model_id}")
        probes["model_detail"] = {"status": detail.status_code, "id": detail.json().get("id")}
        ok &= detail.status_code == 200

        entry = detail.json()
        reference_info = client.get(f"/reference/{entry['dataset']}")
        probes["reference"] = {"status": reference_info.status_code, "dataset": entry["dataset"],
                               "live_source_available": reference_info.json().get("live_source", {}).get("available")}
        ok &= reference_info.status_code == 200

        reference_pred = client.post("/predict", json={"model_id": model_id, "use_reference_history": True})
        reference_body = reference_pred.json() if reference_pred.status_code == 200 else {}
        probes["predict_reference"] = {
            "status": reference_pred.status_code,
            "prediction": reference_body.get("prediction"),
            "forecast": reference_body.get("prediction_timestamps"),
            "history_source": reference_body.get("history_source"),
            "history_end": (reference_body.get("history_used") or {}).get("last_timestamp"),
            "latency_ms": reference_body.get("latency_ms"),
        }
        ok &= reference_pred.status_code == 200 and len(reference_body.get("prediction", [])) == 1

        try:
            frame = reference_data.load_reference(entry["dataset"]).iloc[-int(entry["sequence_length"]):]
            rows = [
                {"timestamp": ts.isoformat(),
                 "features": {name: float(row[i]) for i, name in enumerate(entry["feature_names"])}}
                for ts, row in zip(frame.index, frame.to_numpy(dtype=float))
            ]
            explicit = client.post("/predict", json={"model_id": model_id, "history": rows})
            explicit_body = explicit.json() if explicit.status_code == 200 else {}
            probes["predict_explicit"] = {
                "status": explicit.status_code,
                "prediction": explicit_body.get("prediction"),
                "matches_reference": bool(
                    explicit_body.get("prediction")
                    and abs(explicit_body["prediction"][0] - reference_body["prediction"][0]) < 1e-9
                ),
            }
            ok &= explicit.status_code == 200
        except Exception as exc:  # noqa: BLE001 - report, do not crash the probe
            probes["predict_explicit"] = {"error": str(exc)}
            ok = False

        invalid = client.post("/predict", json={"model_id": "does-not-exist"})
        probes["invalid_model"] = {"status": invalid.status_code, "code": invalid.json().get("code")}
        ok &= invalid.status_code == 404

    return {"ok": bool(ok), "model": model_id, "probes": probes, "elapsed_seconds": round(time.perf_counter() - started, 3)}


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="In-process ASGI smoke test")
    parser.add_argument("--model", default="tcn-instructor-seq48-v1")
    parser.add_argument("--json", action="store_true", help="pretty-print the JSON report")
    args = parser.parse_args(argv)
    summary = _run(args.model)
    print(json.dumps(summary, indent=2 if args.json else None))
    return 0 if summary["ok"] else 1


if __name__ == "__main__":
    sys.exit(main())
