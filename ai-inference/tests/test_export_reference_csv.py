"""Export of the shipped reference series to dashboard-importable CSVs.

These tests read the checked-in ``reference/*.parquet`` only: they are offline
by construction (``conftest.no_network`` also blocks any HTTP attempt).
"""
from __future__ import annotations

import csv
import json
import subprocess
import sys
from pathlib import Path

import pytest

from aquasmart_inference import reference_data
from conftest import REFERENCE_DIR, SERVICE_DIR, requires_reference

EXPORT_SCRIPT = SERVICE_DIR / "scripts" / "export_reference_csv.py"
DATASETS = ("instructor", "usgs", "jena")


def _read(path: Path) -> tuple[list[str], list[list[str]]]:
    with path.open("r", encoding="utf-8", newline="") as handle:
        rows = list(csv.reader(handle))
    return rows[0], rows[1:]


def _meta(dataset: str) -> dict:
    return json.loads((REFERENCE_DIR / f"{dataset}.meta.json").read_text(encoding="utf-8"))


@requires_reference
def test_exports_instructor_csv_with_expected_header_and_span(tmp_path, capsys):
    from scripts import export_reference_csv as exporter

    assert exporter.main(["--dataset", "instructor", "--out", str(tmp_path)]) == 0

    path = tmp_path / "instructor_export.csv"
    header, rows = _read(path)
    assert header == ["timestamp", "Consumption", "Temperature", "Rain", "Sun"]
    assert len(rows) == 46_026
    assert rows[0][0] == "2016-01-01T00:00:00Z"
    assert len(rows[0]) == 5
    # Values are rendered with six decimals and are the reference values.
    reference = reference_data.load_reference("instructor")
    assert rows[0][1] == f"{reference.iloc[0, 0]:.6f}"
    assert rows[-1][0] == "2021-04-01T23:00:00Z"

    captured = capsys.readouterr().out
    assert "46026 rows 2016-01-01T00:00:00Z -> 2021-04-01T23:00:00Z" in captured


@requires_reference
@pytest.mark.parametrize("dataset", DATASETS)
def test_export_matches_reference_contract(dataset, tmp_path):
    from scripts import export_reference_csv as exporter

    summary = exporter.export_dataset(dataset, tmp_path)
    meta = _meta(dataset)

    header, rows = _read(Path(summary["file"]))
    assert header == summary["columns"]
    assert header[1:] == meta["features"]
    assert len(rows) == meta["rows"] == summary["rows"]
    # Timestamps are UTC ISO-8601 and strictly increasing.
    stamps = [row[0] for row in rows]
    assert all(stamp.endswith("Z") and len(stamp) == 20 for stamp in stamps)
    assert stamps == sorted(stamps) and len(set(stamps)) == len(stamps)
    assert stamps[0].startswith(meta["start"][:19])
    assert stamps[-1].startswith(meta["end"][:19])
    assert isinstance(summary["target_variable"], str) and summary["target_variable"] in meta["features"]


@requires_reference
def test_usgs_and_jena_columns_are_import_safe(tmp_path):
    from scripts import export_reference_csv as exporter

    usgs = exporter.export_dataset("usgs", tmp_path)
    header, _rows = _read(Path(usgs["file"]))
    # Commas would break the import's comma-separated header, quotes are awkward.
    assert header == ["timestamp", "Discharge (ft3/s)", "Water temp (degC)", "Specific conductance (uS/cm)"]
    assert usgs["target_variable"] == "Discharge (ft3/s)"
    assert usgs["unit"] == "ft3/s"

    jena = exporter.export_dataset("jena", tmp_path)
    header, _rows = _read(Path(jena["file"]))
    assert len(header) == 8
    assert header[0] == "timestamp"


def test_missing_reference_fails_with_clear_message(tmp_path, monkeypatch):
    from aquasmart_inference import config, reference_data
    from scripts import export_reference_csv as exporter

    empty = tmp_path / "empty_reference"
    empty.mkdir()
    monkeypatch.setenv("AQUASMART_REFERENCE_DIR", str(empty))
    config.reset_settings_cache()
    try:
        assert exporter.main(["--dataset", "usgs", "--out", str(tmp_path / "out")]) == 1
        assert not (tmp_path / "out" / "usgs_export.csv").exists()
        with pytest.raises(FileNotFoundError, match="build_reference --dataset usgs"):
            exporter.export_dataset("usgs", tmp_path / "out")
        assert reference_data.reference_path("usgs").parent == empty
    finally:
        config.reset_settings_cache()


@requires_reference
def test_all_via_command_line(tmp_path):
    import os

    env = {
        **os.environ,
        "AQUASMART_REFERENCE_DIR": str(REFERENCE_DIR),
        "PYTHONPATH": str(SERVICE_DIR),
        "PYTHONIOENCODING": "utf-8",
    }
    completed = subprocess.run(
        [sys.executable, str(EXPORT_SCRIPT), "--all", "--out", str(tmp_path)],
        cwd=str(SERVICE_DIR),
        env=env,
        capture_output=True,
        text=True,
        timeout=180,
    )
    assert completed.returncode == 0, completed.stderr
    assert sorted(path.name for path in tmp_path.glob("*.csv")) == [
        "instructor_export.csv",
        "jena_export.csv",
        "usgs_export.csv",
    ]
    assert completed.stdout.count("[export] ") >= 3
