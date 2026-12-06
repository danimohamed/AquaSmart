"""HTTP API contract tests (FastAPI TestClient)."""
from __future__ import annotations

import json

import numpy as np
import pytest

from conftest import requires_artifacts, requires_reference

pytestmark = requires_artifacts

ERROR_KEYS = {"timestamp", "status", "error", "code", "message", "details"}


def _history_rows(frame, features, rows):
    window = frame.iloc[-rows:]
    return [
        {"timestamp": ts.isoformat(), "features": {name: float(row[i]) for i, name in enumerate(features)}}
        for ts, row in zip(window.index, window.to_numpy(dtype=float))
    ]


def _history_arrays(frame, rows):
    window = frame.iloc[-rows:]
    return {
        "timestamps": [ts.isoformat() for ts in window.index],
        "values": window.to_numpy(dtype=float).tolist(),
    }


def _assert_error(body, status):
    assert set(body) == ERROR_KEYS, body
    assert body["status"] == status
    assert isinstance(body["code"], str) and body["code"]


# -- ops / catalog ---------------------------------------------------------
def test_health(client):
    response = client.get("/health")
    assert response.status_code == 200
    body = response.json()
    assert body["status"] in {"ok", "degraded"}
    assert body["torch_used"] is False
    assert body["models_available"] == 18
    assert body["datasets"] == ["instructor", "jena", "usgs"]
    assert body["uptime_seconds"] >= 0
    assert "version" in body and "timestamp" in body


def test_models_list(client):
    response = client.get("/models")
    assert response.status_code == 200
    body = response.json()
    assert body["count"] == 18
    compact = body["models"][0]
    for key in ("id", "name", "dataset", "sequence_length", "forecast_horizon", "target",
                "target_unit", "version", "metrics", "servable"):
        assert key in compact
    assert "scaler" not in compact


def test_model_detail_by_id_and_name(client):
    by_id = client.get("/models/tcn-instructor-seq48-v1")
    assert by_id.status_code == 200
    assert by_id.json()["id"] == "tcn-instructor-seq48-v1"

    by_name = client.get("/models/TCN", params={"dataset": "usgs", "sequence_length": 24})
    assert by_name.status_code == 200
    assert by_name.json()["id"] == "tcn-usgs-seq24-v1"


def test_model_detail_ambiguous_returns_400_with_candidates(client):
    response = client.get("/models/LSTM")
    assert response.status_code == 400
    body = response.json()
    _assert_error(body, 400)
    assert body["code"] == "ambiguous_model"
    assert len(body["details"]["candidates"]) == 9


def test_model_detail_unknown_returns_404(client):
    response = client.get("/models/nope-seq1-v9")
    assert response.status_code == 404
    _assert_error(response.json(), 404)


def test_dataset_mismatch_in_query_returns_400(client):
    response = client.get("/models/tcn-instructor-seq48-v1", params={"dataset": "usgs"})
    assert response.status_code == 400
    assert response.json()["code"] == "dataset_mismatch"


def test_datasets_endpoint(client):
    body = client.get("/datasets").json()["datasets"]
    assert set(body) == {"jena", "usgs", "instructor"}
    assert body["jena"]["is_proxy"] is True
    assert body["instructor"]["is_water_consumption"] is True
    assert body["usgs"]["step_minutes"] == 1440.0


# -- predictable errors ----------------------------------------------------
def test_invalid_model_id_returns_404(client):
    response = client.post("/predict", json={"model_id": "no-such-model", "use_reference_history": True})
    assert response.status_code == 404
    _assert_error(response.json(), 404)


def test_schema_violation_returns_422_contract(client):
    response = client.post("/predict", json={"history": []})
    assert response.status_code == 422
    _assert_error(response.json(), 422)


def test_missing_history_returns_422(client):
    response = client.post("/predict", json={"model_id": "tcn-instructor-seq48-v1"})
    assert response.status_code == 422
    assert response.json()["code"] == "invalid_input"


# -- explicit history ------------------------------------------------------
@requires_reference
def test_predict_explicit_rows(client, reference):
    entry = client.get("/models/tcn-instructor-seq48-v1").json()
    rows = _history_rows(reference["instructor"], entry["feature_names"], 48)
    response = client.post("/predict", json={"model_id": entry["id"], "history": rows})
    assert response.status_code == 200, response.text
    body = response.json()
    assert len(body["prediction"]) == 1 and np.isfinite(body["prediction"][0])
    assert body["prediction_timestamps"] == ["2021-04-02T00:00:00+00:00"]
    assert body["latency_ms"] >= 0
    assert body["latency_ms"] < 200  # documented single-window budget (numPy, tallest TCN)
    assert body["scaler_source"].startswith("training-run")
    assert body["input_checks"]["rows"] == 48
    assert body["input_checks"]["feature_order_verified"] is True
    assert body["history_used"]["source"] == "explicit"


@requires_reference
def test_predict_parallel_arrays_matches_rows(client, reference):
    entry = client.get("/models/lstm-usgs-seq48-v1").json()
    rows = client.post("/predict", json={"model_id": entry["id"],
                                         "history": _history_rows(reference["usgs"], entry["feature_names"], 48)})
    arrays = client.post("/predict", json={"model_id": entry["id"], **_history_arrays(reference["usgs"], 48)})
    assert rows.status_code == arrays.status_code == 200
    assert rows.json()["prediction"] == pytest.approx(arrays.json()["prediction"], rel=1e-9)


@requires_reference
def test_predict_permuted_feature_dict_rejected(client, reference):
    entry = client.get("/models/tcn-instructor-seq48-v1").json()
    rows = _history_rows(reference["instructor"], entry["feature_names"], 48)
    for row in rows:
        row["features"] = {"not-a-feature": 1.0}
    response = client.post("/predict", json={"model_id": entry["id"], "history": rows})
    assert response.status_code == 422
    assert "missing" in response.json()["details"]


@requires_reference
def test_predict_wrong_row_count_rejected(client, reference):
    entry = client.get("/models/tcn-instructor-seq48-v1").json()
    for rows in (24, 72):
        payload = {"model_id": entry["id"],
                   "history": _history_rows(reference["instructor"], entry["feature_names"], rows)}
        response = client.post("/predict", json={"model_id": entry["id"], "history": payload["history"]})
        assert response.status_code == 422
        assert str(48) in response.json()["message"]


@requires_reference
def test_predict_nan_rejected(client, reference):
    entry = client.get("/models/tcn-instructor-seq48-v1").json()
    rows = _history_rows(reference["instructor"], entry["feature_names"], 48)
    rows[5]["features"]["Consumption"] = float("nan")
    raw = json.dumps({"model_id": entry["id"], "history": rows})  # python emits `NaN`
    response = client.post("/predict", content=raw, headers={"content-type": "application/json"})
    assert response.status_code == 422
    _assert_error(response.json(), 422)


@requires_reference
def test_predict_null_value_rejected(client, reference):
    entry = client.get("/models/tcn-instructor-seq48-v1").json()
    rows = _history_rows(reference["instructor"], entry["feature_names"], 48)
    rows[5]["features"]["Consumption"] = None
    response = client.post("/predict", json={"model_id": entry["id"], "history": rows})
    assert response.status_code == 422
    _assert_error(response.json(), 422)


@requires_reference
def test_predict_duplicate_timestamp_rejected(client, reference):
    entry = client.get("/models/tcn-instructor-seq48-v1").json()
    rows = _history_rows(reference["instructor"], entry["feature_names"], 48)
    rows[-1]["timestamp"] = rows[-2]["timestamp"]
    response = client.post("/predict", json={"model_id": entry["id"], "history": rows})
    assert response.status_code == 422
    assert "Duplicate" in response.json()["message"]


@requires_reference
def test_predict_wrong_frequency_rejected(client, reference):
    entry = client.get("/models/tcn-instructor-seq48-v1").json()
    rows = _history_rows(reference["instructor"], entry["feature_names"], 48)
    # Drop one row and shift everything by 2 hours -> 2h spacing.
    rows = rows[:-1]
    for row in rows:
        row["timestamp"] = (np.datetime64(row["timestamp"]) + np.timedelta64(0, "h")).astype(str)
    response = client.post("/predict", json={"model_id": entry["id"], "history": rows})
    assert response.status_code == 422


@requires_reference
def test_predict_dataset_guard_rejects_cross_dataset(client, reference):
    # Model trained on KIT + guard saying jena -> rejected before any numerics.
    rows = _history_rows(reference["jena"], ["Consumption"], 48)
    response = client.post("/predict", json={"model_id": "tcn-instructor-seq48-v1", "dataset": "jena",
                                             "history": rows})
    assert response.status_code == 400
    assert response.json()["code"] == "dataset_mismatch"


# -- reference history -----------------------------------------------------
@requires_reference
def test_predict_reference_history(client):
    response = client.post("/predict", json={"model_id": "lstm-usgs-seq72-v1", "use_reference_history": True})
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["history_used"]["count"] == 72
    assert body["history_used"]["last_timestamp"].startswith("2019-12-31")
    assert body["prediction_timestamps"] == ["2020-01-01T00:00:00+00:00"]
    assert body["history_used"]["source"] == "snapshot"
    # Flattened provenance fields (backward-compatible additions).
    assert body["history_source"] == "snapshot"
    assert body["history_first_timestamp"] == body["history_used"]["first_timestamp"]
    assert body["history_last_timestamp"] == "2019-12-31T00:00:00+00:00"
    assert body["forecast_timestamp"] == "2020-01-01T00:00:00+00:00"
    assert body["live_rows_added"] == 0
    assert body["live_cache_age_minutes"] is None


@requires_reference
def test_predict_reference_before_timestamp(client):
    response = client.post("/predict", json={"model_id": "tcn-jena-seq24-v1", "use_reference_history": True,
                                             "before_timestamp": "2015-01-02T00:00:00Z"})
    assert response.status_code == 200
    body = response.json()
    assert body["history_used"]["last_timestamp"] == "2015-01-01T23:00:00+00:00"
    assert body["prediction_timestamps"] == ["2015-01-02T00:00:00+00:00"]


@requires_reference
def test_predict_before_timestamp_too_early_returns_404(client):
    response = client.post("/predict", json={"model_id": "tcn-jena-seq72-v1", "use_reference_history": True,
                                             "before_timestamp": "2009-01-02T00:00:00Z"})
    assert response.status_code == 404
    assert response.json()["code"] == "reference_unavailable"


@requires_reference
def test_predict_live_rejected_for_non_usgs(client):
    # Jena and KIT have no live source: a clear 422 explaining snapshot-only.
    response = client.post("/predict", json={"model_id": "tcn-instructor-seq24-v1",
                                             "use_reference_history": True, "reference_source": "live"})
    assert response.status_code == 422
    body = response.json()
    _assert_error(body, 422)
    assert body["code"] == "live_source_unavailable"
    assert body["details"]["snapshot_only"] is True


@requires_reference
def test_predict_usgs_live_without_network_or_permission_degrades(client):
    # AQUASMART_ALLOW_ONLINE_DATA=false (conftest) -> live is served as a
    # fallback from the snapshot, with a warning, and never fails the request.
    response = client.post("/predict", json={"model_id": "lstm-usgs-seq24-v1", "use_reference_history": True,
                                             "reference_source": "live"})
    assert response.status_code == 200
    body = response.json()
    assert body["history_source"] == "fallback"
    assert "disabled" in body["live_warning"]
    assert body["live_rows_added"] == 0 and body["live_cache_age_minutes"] is None
    assert body["history_last_timestamp"].startswith("2019-12-31")


def test_invalid_reference_source_rejected(client):
    response = client.post("/predict", json={"model_id": "tcn-instructor-seq48-v1",
                                             "use_reference_history": True, "reference_source": "stream"})
    assert response.status_code == 422

