"""Input validation: feature order, shapes, timestamps, scaling."""
from __future__ import annotations

import numpy as np
import pandas as pd
import pytest

from conftest import requires_artifacts, requires_reference

from aquasmart_inference import preprocessing
from aquasmart_inference.errors import InvalidInput


def _hourly_window(rows: int = 48, n_features: int = 4, start: str = "2021-03-01T00:00:00") -> tuple:
    timestamps = pd.date_range(start, periods=rows, freq="h")
    values = np.tile(np.arange(1.0, n_features + 1), (rows, 1))
    return timestamps, values


@requires_artifacts
def test_permuted_features_rejected():
    from aquasmart_inference.registry import load_registry

    entry = load_registry().get("tcn-instructor-seq48-v1")
    permuted = list(reversed(entry["feature_names"]))
    with pytest.raises(InvalidInput) as err:
        preprocessing.check_feature_order(permuted, entry["feature_names"])
    assert err.value.details["same_set_different_order"] is True
    # Order that is preserved passes.
    preprocessing.check_feature_order(entry["feature_names"], entry["feature_names"])


def test_too_short_and_too_long_windows_rejected():
    ts, values = _hourly_window(rows=47)
    with pytest.raises(InvalidInput, match="exactly 48"):
        preprocessing.check_timeline(pd.DatetimeIndex(ts), 60.0, 48)
    ts, _ = _hourly_window(rows=49)
    with pytest.raises(InvalidInput, match="exactly 48"):
        preprocessing.check_timeline(pd.DatetimeIndex(ts), 60.0, 48)


def test_nan_and_inf_rejected():
    ts, values = _hourly_window()
    bad = values.copy()
    bad[3, 1] = np.nan
    with pytest.raises(InvalidInput) as err:
        preprocessing.validate_values(bad, ["a", "b", "c", "d"])
    assert err.value.details["rows"] == [3]
    bad[3, 1] = np.inf
    with pytest.raises(InvalidInput):
        preprocessing.validate_values(bad, ["a", "b", "c", "d"])


def test_duplicate_timestamps_rejected():
    ts, _ = _hourly_window()
    ts = ts.tolist()
    ts[11] = ts[10]
    with pytest.raises(InvalidInput, match="Duplicate"):
        preprocessing.check_timeline(pd.DatetimeIndex(ts), 60.0, 48)


def test_wrong_frequency_rejected():
    ts = pd.date_range("2021-03-01", periods=48, freq="30min")
    with pytest.raises(InvalidInput, match="frequency"):
        preprocessing.check_timeline(ts, 60.0, 48)


def test_daylight_saving_gap_rejected():
    # Germany 2021-03-28 springs forward: the wall-clock hour 02:00 does not exist,
    # so 03:00 directly follows 01:00 (stored in UTC, as the API receives it).
    ts = pd.date_range("2021-03-27T00:00:00Z", periods=26, freq="h").append(
        pd.date_range("2021-03-28T03:00:00Z", periods=22, freq="h")
    )
    assert len(ts) == 48
    with pytest.raises(InvalidInput) as err:
        preprocessing.check_timeline(ts, 60.0, 48)
    assert ts[26] == pd.Timestamp("2021-03-28T03:00:00Z")
    assert err.value.details["row"] == 26
    assert err.value.details["missing_timestamp"] in (
        "2021-03-28T02:00:00+00:00", "2021-03-28T03:00:00+00:00")  # ceil/offset arithmetic
    assert "daylight-saving" in err.value.message


def test_non_monotonic_rejected():
    ts, _ = _hourly_window()
    swapped = list(ts)
    swapped[5], swapped[6] = swapped[6], swapped[5]
    with pytest.raises(InvalidInput):
        preprocessing.check_timeline(pd.DatetimeIndex(swapped), 60.0, 48)


def test_daily_step_requires_daily_spacing():
    ts = pd.date_range("2019-01-01", periods=48, freq="h")
    with pytest.raises(InvalidInput, match="1440"):
        preprocessing.check_timeline(ts, 1440.0, 48)


def test_scale_and_rescale_roundtrip():
    values = np.array([[1.0, 10.0], [3.0, 30.0]])
    mean, scale = [2.0, 20.0], [1.0, 10.0]
    scaled = preprocessing.scale(values, mean, scale)
    assert scaled.dtype == np.float32
    np.testing.assert_allclose(scaled, [[-1.0, -1.0], [1.0, 1.0]])
    assert preprocessing.rescale_target(1.0, mean, scale) == pytest.approx(3.0)


def test_scaler_shape_mismatch_rejected():
    with pytest.raises(InvalidInput):
        preprocessing.scale(np.ones((48, 3)), [0.0, 0.0], [1.0, 1.0])


@requires_reference
def test_reference_windows_have_native_uniform_step(reference):
    """Every dataset is continuous at its native step except the *documented*
    instructor spring-forward hours (no 02:00 observation that day)."""
    instructor_exceptions = {
        pd.Timestamp(f"{year}-03-{day:02d} 02:00:00")
        for year, day in ((2016, 27), (2017, 26), (2018, 25), (2019, 31), (2020, 29), (2021, 28))
    }
    for name, frame in reference.items():
        step = pd.Timedelta(minutes=1440.0 if name == "usgs" else 60.0)
        expected = pd.date_range(frame.index[0], frame.index[-1], freq=step)
        missing = expected.difference(frame.index)
        if name == "instructor":
            assert set(missing) == instructor_exceptions
        else:
            assert len(missing) == 0, name
        assert not frame.index.duplicated().any()
        assert np.isfinite(frame.to_numpy()).all()
        assert set(frame.index) <= set(expected)
