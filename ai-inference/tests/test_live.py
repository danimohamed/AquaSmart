"""Live USGS support: mocked HTTP only (the ``no_network`` fixture blocks sockets).

Every test here intercepts ``live_data.http_fetch_text`` (the module attribute,
so requests coming through the FastAPI app are covered too) and serves a
synthetic NWIS daily-values RDB response.
"""
from __future__ import annotations

import datetime as dt
import os
import time

import numpy as np
import pandas as pd
import pytest

from conftest import requires_artifacts, requires_reference

from aquasmart_inference import live_data
from aquasmart_inference.errors import InvalidInput

pytestmark = [requires_artifacts, requires_reference]

SNAPSHOT_END = pd.Timestamp("2019-12-31")
SITE = "01646500"

# (date, discharge, water temp, specific conductance)
LIVE_ROWS = [
    ("2020-01-01", 7000.0, 5.0, 300.0),
    ("2020-01-02", 7100.0, 4.8, 295.0),
    ("2020-01-03", 7200.0, 4.5, 290.0),
    ("2020-01-04", None, None, 285.0),   # provisional day: no mean reported yet -> ffill
    ("2020-01-05", 7400.0, 4.0, 280.0),
]


def _rdb(rows=LIVE_ROWS) -> str:
    """Minimal multi-parameter NWIS daily-values RDB (mean statistic 00003).

    Column names follow the real multi-parameter NWIS layout
    ``<site>_<parameter>_<statistic>`` (``01646500_00060_00003``), plus ``_cd``
    qualification columns.
    """
    header = ["agency_cd", "site_no", "datetime"]
    formats = ["5s", "15s", "20d"]
    for code in ("00060", "00010", "00095"):
        header += [f"{SITE}_{code}_00003", f"{SITE}_{code}_00003_cd"]
        formats += ["12n", "1s"]
    lines = [
        "# USGS provisional data",
        "#",
        "\t".join(header),
        "\t".join(formats),
    ]
    for date, discharge, temp, conduct in rows:
        values = ["" if v is None else f"{v:.3f}" for v in (discharge, temp, conduct)]
        lines.append("\t".join(["USGS", SITE, date, values[0], "A", values[1], "A", values[2], "A"]))
    return "\n".join(lines) + "\n"


class Recorder:
    """Replaces ``http_fetch_text``; records URLs and can fail on demand."""

    def __init__(self, payload: str | None = None, error: Exception | None = None):
        self.payload = payload
        self.error = error
        self.calls: list[str] = []

    def __call__(self, url: str, timeout: float) -> str:
        self.calls.append(url)
        if self.error is not None:
            raise self.error
        return self.payload


def _post(client, **payload):
    return client.post("/predict", json={"use_reference_history": True, **payload})


# ---------------------------------------------------------------------------
# URL / parsing / merge
# ---------------------------------------------------------------------------
def test_live_url_matches_research_fetch_parameter(live_cache, monkeypatch):
    recorder = Recorder(_rdb())
    monkeypatch.setattr(live_data, "http_fetch_text", recorder)
    from aquasmart_inference import reference_data

    snapshot = reference_data.load_reference("usgs")
    result = live_data.live_usgs_frame(snapshot, ["Discharge (ft3/s)", "Water temp (degC)",
                                                  "Specific conductance (uS/cm)"],
                                       today=dt.date(2020, 1, 6))
    assert len(recorder.calls) == 1
    url = recorder.calls[0]
    assert url.startswith("https://waterservices.usgs.gov/nwis/dv/?format=rdb")
    assert "sites=01646500" in url
    assert "startDT=2020-01-01" in url
    assert "endDT=2020-01-06" in url
    assert "parameterCd=00060,00010,00095" in url
    assert "siteStatus=all" in url
    assert result.source == "live" and result.ok


def test_parsing_accepts_both_nwis_column_layouts(live_cache):
    # Single-parameter layout (<index>_<site>_<param>) and multi-parameter layout
    # (<site>_<param>_<stat>) must both be understood (research parser or fallback).
    single = (
        "# c\n#\nagency_cd\tsite_no\tdatetime\t84845_01646500_00060\t84845_01646500_00060_cd\n"
        "5s\t15s\t20d\t12n\t1s\nUSGS\t01646500\t2020-01-01\t7000\tA\n"
    )
    multi = _rdb()
    features = ["Discharge (ft3/s)", "Water temp (degC)", "Specific conductance (uS/cm)"]
    parsed_single = live_data._series_for_parameter(live_data._parse_rdb(single), "00060")
    assert parsed_single.loc["2020-01-01"] == 7000.0
    parsed_multi = live_data._series_for_parameter(live_data._parse_rdb(multi), "00060")
    assert parsed_multi.loc["2020-01-01"] == 7000.0
    frame = live_data.parse_live_response(multi, ["00060", "00010", "00095"], features)
    assert list(frame.columns) == features


def test_merge_pads_gap_and_ffill_dropna(live_cache, monkeypatch):
    monkeypatch.setattr(live_data, "http_fetch_text", Recorder(_rdb()))
    from aquasmart_inference import reference_data

    snapshot = reference_data.load_reference("usgs")
    features = list(snapshot.columns)
    result = live_data.live_usgs_frame(snapshot, features, today=dt.date(2020, 1, 6))
    merged = result.frame
    assert result.rows_added == 5
    assert merged.index[-1] == pd.Timestamp("2020-01-05")
    # The provisional day without a reported mean is carried forward (ffill).
    assert merged.loc["2020-01-04", "Discharge (ft3/s)"] == 7200.0
    assert merged.loc["2020-01-04", "Water temp (degC)"] == 4.5
    # Snapshot part is untouched.
    pd.testing.assert_frame_equal(merged.loc[:SNAPSHOT_END], snapshot)


def test_cache_written_with_meta(live_cache, monkeypatch):
    monkeypatch.setattr(live_data, "http_fetch_text", Recorder(_rdb()))
    from aquasmart_inference import reference_data

    snapshot = reference_data.load_reference("usgs")
    live_data.live_usgs_frame(snapshot, list(snapshot.columns), today=dt.date(2020, 1, 6))
    parquet, meta = live_data.cache_paths()
    assert parquet.exists() and meta.exists()
    import json

    meta_json = json.loads(meta.read_text(encoding="utf-8"))
    assert meta_json["site_id"] == SITE and meta_json["live_rows_added"] == 5


# ---------------------------------------------------------------------------
# TTL
# ---------------------------------------------------------------------------
def test_fresh_cache_is_reused_without_network(live_cache, monkeypatch):
    recorder = Recorder(_rdb())
    monkeypatch.setattr(live_data, "http_fetch_text", recorder)
    from aquasmart_inference import reference_data

    snapshot = reference_data.load_reference("usgs")
    features = list(snapshot.columns)
    live_data.live_usgs_frame(snapshot, features, today=dt.date(2020, 1, 6))
    assert len(recorder.calls) == 1

    monkeypatch.setattr(live_data, "http_fetch_text", Recorder(error=AssertionError("network used")))
    again = live_data.live_usgs_frame(snapshot, features, today=dt.date(2020, 1, 6))
    assert again.cache_hit is True and again.source == "live" and again.rows_added == 5
    assert again.cache_age_minutes is not None and again.cache_age_minutes < 720


def test_expired_cache_triggers_refetch(live_cache, monkeypatch):
    recorder = Recorder(_rdb())
    monkeypatch.setattr(live_data, "http_fetch_text", recorder)
    from aquasmart_inference import reference_data

    snapshot = reference_data.load_reference("usgs")
    features = list(snapshot.columns)
    live_data.live_usgs_frame(snapshot, features, today=dt.date(2020, 1, 6))
    parquet, _ = live_data.cache_paths()
    old = time.time() - 800 * 60  # older than the 720-minute TTL
    os.utime(parquet, (old, old))

    refreshed = Recorder(_rdb())
    monkeypatch.setattr(live_data, "http_fetch_text", refreshed)
    result = live_data.live_usgs_frame(snapshot, features, today=dt.date(2020, 1, 6))
    assert len(refreshed.calls) == 1 and result.cache_hit is False


# ---------------------------------------------------------------------------
# Graceful degradation
# ---------------------------------------------------------------------------
def test_network_failure_falls_back(live_cache, monkeypatch):
    monkeypatch.setattr(live_data, "http_fetch_text", Recorder(error=OSError("connection reset")))
    from aquasmart_inference import reference_data

    snapshot = reference_data.load_reference("usgs")
    result = live_data.live_usgs_frame(snapshot, list(snapshot.columns), today=dt.date(2020, 1, 6))
    assert result.source == "fallback"
    assert result.warning and "connection reset" in result.warning
    pd.testing.assert_frame_equal(result.frame, snapshot)


def test_network_failure_uses_stale_cache(live_cache, monkeypatch):
    monkeypatch.setattr(live_data, "http_fetch_text", Recorder(_rdb()))
    from aquasmart_inference import reference_data

    snapshot = reference_data.load_reference("usgs")
    features = list(snapshot.columns)
    live_data.live_usgs_frame(snapshot, features, today=dt.date(2020, 1, 6))
    parquet, _ = live_data.cache_paths()
    old = time.time() - 5000 * 60
    os.utime(parquet, (old, old))

    monkeypatch.setattr(live_data, "http_fetch_text", Recorder(error=TimeoutError("timed out")))
    result = live_data.live_usgs_frame(snapshot, features, today=dt.date(2020, 1, 6))
    assert result.source == "fallback" and result.cache_hit is True
    assert result.rows_added == 5 and result.cache_age_minutes > 4000


def test_malformed_response_falls_back(live_cache, monkeypatch):
    monkeypatch.setattr(live_data, "http_fetch_text", Recorder("# only comments\n"))
    from aquasmart_inference import reference_data

    snapshot = reference_data.load_reference("usgs")
    result = live_data.live_usgs_frame(snapshot, list(snapshot.columns), today=dt.date(2020, 1, 6))
    assert result.source == "fallback" and result.rows_added == 0


def test_online_disabled_serves_snapshot(live_cache, monkeypatch):
    from aquasmart_inference import config, reference_data

    monkeypatch.setenv("AQUASMART_ALLOW_ONLINE_DATA", "false")
    config.reset_settings_cache()
    snapshot = reference_data.load_reference("usgs")
    result = live_data.live_usgs_frame(snapshot, list(snapshot.columns))
    assert result.source == "fallback" and "disabled" in result.warning


# ---------------------------------------------------------------------------
# HTTP API
# ---------------------------------------------------------------------------
def test_predict_live_through_api(client, live_cache, monkeypatch):
    monkeypatch.setattr(live_data, "http_fetch_text", Recorder(_rdb()))
    response = _post(client, model_id="lstm-usgs-seq48-v1", reference_source="live")
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["history_source"] == "live"
    assert body["live_rows_added"] == 5
    assert body["live_cache_age_minutes"] is not None and body["live_cache_age_minutes"] < 1
    assert body["history_last_timestamp"] == "2020-01-05T00:00:00+00:00"
    assert body["forecast_timestamp"] == "2020-01-06T00:00:00+00:00"
    assert body["history_first_timestamp"] == "2019-11-19T00:00:00+00:00"  # 48 daily rows
    assert body["history_used"]["source"] == "live"
    assert "live_warning" not in body
    assert len(body["prediction"]) == 1 and np.isfinite(body["prediction"][0])


def test_predict_live_network_failure_through_api(client, live_cache, monkeypatch):
    monkeypatch.setattr(live_data, "http_fetch_text", Recorder(error=OSError("no route to host")))
    response = _post(client, model_id="tcn-usgs-seq24-v1", reference_source="live")
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["history_source"] == "fallback"
    assert body["live_rows_added"] == 0
    assert body["live_cache_age_minutes"] is None
    assert "no route to host" in body["live_warning"]
    assert body["forecast_timestamp"] == "2020-01-01T00:00:00+00:00"
    # Fallback lands exactly on the snapshot end -> no "stale history" hint needed.
    assert body["history_last_timestamp"] == "2019-12-31T00:00:00+00:00"
    assert "realtime_hint" not in body
    assert body["upstream_latency_ms"] >= 0


def test_predict_live_reports_upstream_latency(client, live_cache, monkeypatch):
    monkeypatch.setattr(live_data, "http_fetch_text", Recorder(_rdb()))
    body = _post(client, model_id="tcn-usgs-seq24-v1", reference_source="live").json()
    assert body["history_source"] == "live"
    assert isinstance(body["upstream_latency_ms"], float) and body["upstream_latency_ms"] >= 0
    assert body["input_checks"]["live_lookup_ms"] == body["upstream_latency_ms"]
    assert "realtime_hint" not in body  # history reaches the end of the live series


def test_predict_live_fallback_uses_stale_cache_with_hint(client, live_cache, monkeypatch):
    # Populate then age the cache beyond the TTL; the next fetch fails.
    monkeypatch.setattr(live_data, "http_fetch_text", Recorder(_rdb()))
    _post(client, model_id="tcn-usgs-seq24-v1", reference_source="live")
    parquet, _ = live_data.cache_paths()
    old = time.time() - 5000 * 60
    os.utime(parquet, (old, old))
    monkeypatch.setattr(live_data, "http_fetch_text", Recorder(error=OSError("down")))

    body = _post(client, model_id="tcn-usgs-seq24-v1", reference_source="live").json()
    assert body["history_source"] == "fallback"
    assert body["live_cache_age_minutes"] > 4000
    assert body["live_rows_added"] == 5
    assert body["history_last_timestamp"] == "2020-01-05T00:00:00+00:00"
    assert "down" in body["live_warning"]
    assert "realtime_hint" not in body and "note" not in body


def test_predict_snapshot_reports_zero_live_rows(client):
    body = _post(client, model_id="tcn-usgs-seq24-v1").json()
    assert body["history_source"] == "snapshot"
    assert body["live_rows_added"] == 0 and body["live_cache_age_minutes"] is None
    assert body["forecast_timestamp"] == body["prediction_timestamps"][0] == "2020-01-01T00:00:00+00:00"


@pytest.mark.parametrize("dataset,model_id", [("jena", "tcn-jena-seq24-v1"), ("instructor", "lstm-instructor-seq24-v1")])
def test_live_rejected_for_snapshot_only_datasets(client, dataset, model_id):
    response = _post(client, model_id=model_id, reference_source="live")
    assert response.status_code == 422
    body = response.json()
    assert set(body) == {"timestamp", "status", "error", "code", "message", "details"}
    assert body["code"] == "live_source_unavailable"
    assert body["details"]["dataset"] == dataset
    assert body["details"]["snapshot_only"] is True
    assert "snapshot" in body["message"].lower()


def test_live_rejection_is_a_service_error_type():
    from aquasmart_inference.service import InferenceService

    service = InferenceService()
    entry = service.model("tcn-jena-seq24-v1")
    with pytest.raises(InvalidInput) as err:
        service.reference_window(entry, None, "live")
    assert err.value.code == "live_source_unavailable" and err.value.status == 422


# ---------------------------------------------------------------------------
# /reference/{dataset}
# ---------------------------------------------------------------------------
@pytest.mark.parametrize("dataset", ["jena", "usgs", "instructor"])
def test_reference_endpoint(client, dataset):
    response = client.get(f"/reference/{dataset}")
    assert response.status_code == 200, response.text
    body = response.json()
    for key in ("dataset", "rows", "start", "end", "feature_order", "units",
                "is_proxy", "is_water_consumption", "live_source", "available"):
        assert key in body, key
    assert body["dataset"] == dataset and body["available"] is True
    assert body["rows"] > 0 and body["start"] < body["end"]
    assert body["feature_order"] == [f["name"] for f in body["features"]]
    assert set(body["units"]) == set(body["feature_order"])


def test_reference_endpoint_live_availability_follows_flag(client, monkeypatch):
    # conftest sets AQUASMART_ALLOW_ONLINE_DATA=false unless a test overrides it.
    usgs = client.get("/reference/usgs").json()
    assert usgs["live_source"]["available"] is False
    assert "AQUASMART_ALLOW_ONLINE_DATA" in usgs["live_source"]["note"]
    assert usgs["live_cache"]["max_age_minutes"] == 720
    for dataset in ("jena", "instructor"):
        body = client.get(f"/reference/{dataset}").json()
        assert body["live_source"]["available"] is False
        assert body["live_source"]["kind"] == "none"
        assert "snapshot only" in body["live_source"]["reason"].lower()


def test_reference_endpoint_live_available_when_enabled(client, monkeypatch):
    from aquasmart_inference import config

    monkeypatch.setenv("AQUASMART_ALLOW_ONLINE_DATA", "true")
    config.reset_settings_cache()
    usgs = client.get("/reference/usgs").json()
    assert usgs["live_source"]["available"] is True
    assert usgs["live_source"]["site_id"] == "01646500"
    assert usgs["live_source"]["parameters"] == ["00060", "00010", "00095"]


def test_reference_endpoint_unknown_dataset(client):
    response = client.get("/reference/satellite")
    assert response.status_code == 404
    assert response.json()["code"] == "model_not_found"
