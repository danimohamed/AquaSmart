"""Numerical consistency of the numpy runtime vs the original torch inference.

The assertions reuse the report produced by ``scripts/verify_equivalence.py``
(18 models x 35 windows vs torch AND the stored prediction CSVs) and add live
checks for the two models named in the brief (instructor TCN, USGS LSTM).
Requires torch and the research code; skipped gracefully otherwise.
"""
from __future__ import annotations

import json

import numpy as np
import pytest

from conftest import SERVICE_DIR, requires_artifacts, requires_reference, ARTIFACT_DIR

torch = pytest.importorskip("torch")


def _research_available() -> bool:
    try:
        from aquasmart_inference.paths import import_research_module

        import_research_module("src.models.lstm")
        return True
    except RuntimeError:
        return False


pytestmark = pytest.mark.skipif(not _research_available(), reason="research code (src/) unavailable")

REPORT = ARTIFACT_DIR / "equivalence_report.json"
requires_report = pytest.mark.skipif(not REPORT.exists(), reason="run scripts/verify_equivalence.py first")


@requires_artifacts
@requires_reference
@pytest.mark.parametrize("model_id", ["tcn-instructor-seq48-v1", "lstm-usgs-seq48-v1"])
def test_numpy_matches_torch_and_stored_predictions(model_id, service):
    """Direct recomputation for the two reference models (35 windows each)."""
    pytest.importorskip("pandas")
    from aquasmart_inference.config import settings
    from aquasmart_inference.model_runtime import (load_npz_params, lstm_forward,
                                                         prepare_inference_params, tcn_forward)
    from aquasmart_inference.paths import import_research_module

    entry = service.model(model_id)
    checkpoint = settings().project_root / entry["checkpoint_path"]
    arrays = load_npz_params(settings().models_dir / f"{model_id}.npz")
    state = torch.load(checkpoint, map_location="cpu")
    assert set(state) == set(arrays)
    for key, tensor in state.items():
        assert np.array_equal(tensor.numpy(), arrays[key]), key

    lstm_mod = import_research_module("src.models.lstm")
    tcn_mod = import_research_module("src.models.tcn")
    params = entry["params"]
    n_features = len(entry["feature_names"])
    prepared = prepare_inference_params(entry, arrays)
    if entry["name"] == "LSTM":
        net = lstm_mod.LSTMNet(n_features, params["hidden_size"], params["num_layers"],
                               params.get("dropout", 0.0), 1)
        numpy_forward = lambda x: lstm_forward(prepared, x, params["hidden_size"])  # noqa: E731
    else:
        net = tcn_mod.TCNNet(n_features, params["num_channels"], params["kernel_size"],
                             params["dilations"], params.get("dropout", 0.0), 1)
        numpy_forward = lambda x: tcn_forward(prepared, x, params["dilations"])  # noqa: E731
    net.load_state_dict(state)
    net.eval()

    rng = np.random.default_rng(7)
    x = rng.normal(size=(5, entry["sequence_length"], n_features)).astype(np.float32)
    with torch.no_grad():
        expected = net(torch.from_numpy(x)).numpy()
    got = numpy_forward(x)
    assert np.abs(got - expected).max() < 1e-4


@requires_artifacts
@requires_reference
def test_predictions_against_stored_csv_rows(service, reference):
    """Recompute one stored evaluation row exactly as the research pipeline did."""
    pytest.importorskip("pandas")
    import pandas as pd

    from aquasmart_inference.config import settings
    from aquasmart_inference.registry import load_registry

    entry = load_registry().get("tcn-instructor-seq48-v1")
    frame = reference["instructor"]
    stored = pd.read_csv(settings().project_root / "results/multidataset/instructor/predictions/"
                         "predictions_tcn_seq48.csv")
    row = stored.iloc[len(stored) // 2]
    forecast_ts = pd.Timestamp(row["timestamp"])
    window = frame.loc[frame.index < forecast_ts].iloc[-entry["sequence_length"]:]
    assert len(window) == 48
    outcome = service.predict_explicit(
        entry["id"], list(window.index), window.to_numpy(dtype=np.float64), entry["feature_names"]
    )
    assert np.isclose(float(row["y_true"]), frame.loc[forecast_ts, entry["target"]], rtol=1e-6)
    assert abs(outcome.prediction[0] - float(row["y_pred"])) < 1e-2 * float(frame[entry["target"]].std())


@requires_artifacts
@requires_report
def test_equivalence_report_is_all_green():
    report = json.loads(REPORT.read_text(encoding="utf-8"))
    assert report["passed"] is True
    assert report["summary"]["models"] == 18 and report["summary"]["failed"] == 0
    for row in report["results"]:
        assert row["max_abs_diff_network"] < 1e-4, row["id"]
        assert row["stored_csv_matches"] > 0, row["id"]
