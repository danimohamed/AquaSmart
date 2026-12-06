"""Registry and artifact loading (model/scaler/feature contracts)."""
from __future__ import annotations

import json

import numpy as np
import pytest

from conftest import requires_artifacts

from aquasmart_inference import features as feat
from aquasmart_inference.errors import AmbiguousModel, ModelNotFound
from aquasmart_inference.model_runtime import load_npz_params
from aquasmart_inference.registry import compact_entry, load_registry


@requires_artifacts
def test_registry_has_eighteen_servable_models():
    registry = load_registry()
    entries = registry.entries
    assert len(entries) == 18
    assert {e["dataset"] for e in entries} == {"jena", "usgs", "instructor"}
    assert {e["name"] for e in entries} == {"LSTM", "TCN"}
    assert {e["sequence_length"] for e in entries} == {24, 48, 72}
    assert all(e["servable"] and e["forecast_horizon"] == 1 for e in entries)


@requires_artifacts
def test_entry_contract_fields():
    entry = load_registry().get("tcn-instructor-seq48-v1")
    for key in ("id", "name", "dataset", "dataset_name", "dataset_kind", "is_proxy",
                "is_water_consumption", "architecture", "params", "sequence_length",
                "forecast_horizon", "feature_names", "target", "target_unit", "frequency",
                "step_minutes", "scaler", "checkpoint_path", "checkpoint_sha256", "version",
                "metrics", "trained_at", "trained_with", "servable", "reference_timeline",
                "artifact", "artifact_sha256"):
        assert key in entry, key
    assert entry["feature_names"] == feat.feature_names("instructor")
    assert entry["target"] == "Consumption"
    assert entry["is_water_consumption"] is True
    assert entry["params"]["dilations"] == [1, 2, 4, 8]
    assert entry["scaler"]["source"] == "training-run"
    assert set(entry["metrics"]) == {"mae", "rmse", "r2"}
    assert entry["reference_timeline"]["end"] == "2021-04-01T23:00:00"


@requires_artifacts
def test_features_and_event_flags_per_dataset():
    registry = load_registry()
    for entry in registry.entries:
        assert entry["feature_names"] == feat.feature_names(entry["dataset"])
        assert len(entry["scaler"]["mean"]) == len(entry["feature_names"])
        assert len(entry["scaler"]["scale"]) == len(entry["feature_names"])
        if entry["dataset"] == "jena":
            assert entry["is_proxy"] is True and entry["is_water_consumption"] is False
        if entry["dataset"] == "instructor":
            assert entry["is_proxy"] is False and entry["is_water_consumption"] is True
        if entry["dataset"] == "usgs":
            assert entry["step_minutes"] == 1440.0


@requires_artifacts
def test_artifact_is_torch_free_npz_and_matches_named_params():
    entry = load_registry().get("lstm-usgs-seq72-v1")
    from aquasmart_inference.config import settings

    path = settings().models_dir / f"{entry['id']}.npz"
    assert path.exists()
    with np.load(path, allow_pickle=False) as data:
        assert "__format_version__" in data.files
        arrays = {k: data[k] for k in data.files if not k.startswith("__")}
    assert arrays["lstm.weight_ih_l0"].shape == (4 * entry["params"]["hidden_size"], len(entry["feature_names"]))
    assert load_npz_params(path)["head.bias"].shape == (1,)


@requires_artifacts
def test_lookup_by_id_name_and_dataset():
    registry = load_registry()
    by_id = registry.lookup("tcn-instructor-seq48-v1")
    assert by_id["id"] == "tcn-instructor-seq48-v1"
    by_name = registry.lookup("TCN", dataset="instructor", sequence_length=48)
    assert by_name["id"] == "tcn-instructor-seq48-v1"
    with pytest.raises(AmbiguousModel) as err:
        registry.lookup("LSTM")
    assert len(err.value.details["candidates"]) == 9


@requires_artifacts
def test_unknown_model_raises_model_not_found():
    with pytest.raises(ModelNotFound):
        load_registry().get("gru-jena-seq999-v9")


@requires_artifacts
def test_compact_entry_is_a_projection():
    entry = load_registry().entries[0]
    compact = compact_entry(entry)
    assert compact["id"] == entry["id"]
    assert "scaler" not in compact and "checkpoint_sha256" not in compact


@requires_artifacts
def test_train_statistics_snapshots_are_recorded():
    from aquasmart_inference.config import settings

    stats = json.loads(settings().train_stats_path.read_text(encoding="utf-8"))
    entry = load_registry().get("tcn-instructor-seq48-v1")
    for feature_index, mean in enumerate(stats["instructor"]["mean"]):
        assert np.isclose(mean, entry["scaler"]["mean"][feature_index], rtol=1e-12)
    assert stats["instructor"]["values_sha256"] == entry["scaler"]["data_sha256"]
