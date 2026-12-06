"""Reference data must reproduce exactly what the research pipeline loaded.

These tests re-run ``src/data/registry.load_dataset`` through the *original*
training config and compare the reference series value-by-value, so a drift in
cleaning/scaling inputs would fail loudly instead of silently changing the
model's inputs. Requires the research code and raw data; skipped otherwise.
"""
from __future__ import annotations

import numpy as np
import pandas as pd
import pytest

from conftest import requires_reference

pytest.importorskip("pandas")


def _research():
    try:
        from aquasmart_inference.paths import import_research_module

        utils = import_research_module("src.utils")
        registry = import_research_module("src.data.registry")
        return utils.get_config(), registry
    except RuntimeError:
        pytest.skip("research code (src/) unavailable")


@requires_reference
def test_instructor_reference_equals_load_dataset(reference):
    cfg, registry = _research()
    spec = registry.load_dataset(cfg, "instructor")
    ref = reference["instructor"]
    assert list(spec.frame.index) == list(ref.index)
    np.testing.assert_array_equal(spec.frame.to_numpy(dtype=float), ref.to_numpy(dtype=float))


@requires_reference
def test_usgs_reference_equals_load_dataset(reference):
    cfg, registry = _research()
    spec = registry.load_dataset(cfg, "usgs")
    ref = reference["usgs"]
    assert list(spec.frame.index) == list(ref.index)
    np.testing.assert_array_equal(spec.frame.to_numpy(dtype=float), ref.to_numpy(dtype=float))


@requires_reference
def test_jena_reference_equals_processed_series(reference):
    """Jena hourly values = the processed parquet the results were produced from."""
    from aquasmart_inference import reference_data

    path = reference_data._jena_processed_path(reference_data._require_project_root(), _research()[0])
    if not path.exists():
        pytest.skip("processed jena parquet absent")
    processed = pd.read_parquet(path).drop(columns=["partition"])
    ref = reference["jena"]
    assert list(processed.index) == list(ref.index)
    np.testing.assert_allclose(processed.to_numpy(dtype=float), ref.to_numpy(dtype=float), rtol=0, atol=1e-9)


def test_usgs_repair_reproduces_ffill_dropna():
    """The reference builder reproduces ``ffill().dropna()`` on a synthetic gap."""
    from aquasmart_inference.reference_data import _repair_final_internal_gap

    index = pd.date_range("2020-01-01", periods=10, freq="D")
    frame = pd.DataFrame({"a": np.arange(10.0), "b": np.arange(10.0)}, index=index)
    frame.loc[index[7]:, "b"] = np.nan  # trailing gap
    frame.loc[index[3], "a"] = np.nan   # interior single-day gap
    repaired, n = _repair_final_internal_gap(frame)
    expected = frame.ffill().dropna()
    pd.testing.assert_frame_equal(repaired, expected)
    assert n == 1
