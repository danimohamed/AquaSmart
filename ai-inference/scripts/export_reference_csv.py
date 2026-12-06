"""Export the reference series as CSVs that can be imported into measurement-service.

The demo imports the three research datasets through the dashboard
(`POST /measurement/api/import`, multipart CSV). This helper turns the
deployment-ready reference copies (`reference/<dataset>.parquet`, built by
``python -m aquasmart_inference.build_reference``) into import-ready files:

* timestamps as UTC ISO-8601 (``%Y-%m-%dT%H:%M:%SZ``, the format the import
  service parses as unambiguous UTC),
* the exact feature column names and order the models were trained on (so the
  series created in the database matches ``datasetKeyOf``/the registry),
* floats with six decimals (enough for every dataset here; values are
  float64 in the parquet but physically meaningful at ~1e-6).

Nothing is retrained or recomputed: the CSVs are a faithful rendering of the
shipped parquet, never a new cleaning of the raw data.

Usage::

    python -m scripts.export_reference_csv --dataset instructor --out DIR
    python -m scripts.export_reference_csv --all --out DIR
    python -m scripts.export_reference_csv                # all -> current dir
"""
from __future__ import annotations

import argparse
import csv
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, List, Sequence

import pandas as pd

from aquasmart_inference import features as feat
from aquasmart_inference import reference_data

TIMESTAMP_COLUMN = "timestamp"
TIMESTAMP_FORMAT = "%Y-%m-%dT%H:%M:%SZ"
FLOAT_DECIMALS = 6


@dataclass(frozen=True)
class ExportSpec:
    """How one reference dataset is rendered for the import endpoint."""

    dataset: str
    filename: str
    #: ``targetVariable`` / ``unit`` to pick in the import form.
    target_variable: str
    target_unit: str
    #: ``datasetKind`` to pick in the import form.
    dataset_kind: str

    @property
    def columns(self) -> List[str]:
        return [TIMESTAMP_COLUMN, *feat.feature_names(self.dataset)]


EXPORT_SPECS: Dict[str, ExportSpec] = {
    "instructor": ExportSpec(
        dataset="instructor",
        filename="instructor_export.csv",
        target_variable="Consumption",
        target_unit=feat.TARGET_UNITS["instructor"],
        dataset_kind="WATER_CONSUMPTION",
    ),
    "usgs": ExportSpec(
        dataset="usgs",
        filename="usgs_export.csv",
        target_variable="Discharge (ft3/s)",
        target_unit=feat.TARGET_UNITS["usgs"],
        dataset_kind="RIVER_DISCHARGE",
    ),
    "jena": ExportSpec(
        dataset="jena",
        filename="jena_export.csv",
        target_variable="T (degC)",
        target_unit=feat.TARGET_UNITS["jena"],
        dataset_kind="METEOROLOGICAL_PROXY",
    ),
}


def export_dataset(dataset: str, out_dir: Path) -> Dict[str, object]:
    """Write ``<dataset>_export.csv`` into ``out_dir`` and return a summary dict.

    Raises ``FileNotFoundError`` when the reference parquet is absent so the CLI
    can exit non-zero with an actionable message.
    """
    spec = EXPORT_SPECS[dataset]
    path = reference_data.reference_path(dataset)
    if not path.exists():
        raise FileNotFoundError(
            f"reference data for '{dataset}' not found at {path}; run "
            f"`python -m aquasmart_inference.build_reference --dataset {dataset}` first"
        )
    frame = reference_data.load_reference(dataset)
    return write_csv(spec, frame, out_dir / spec.filename)


def write_csv(spec: ExportSpec, frame: pd.DataFrame, target: Path) -> Dict[str, object]:
    """Render ``frame`` (index = timestamps) as the import CSV."""
    target.parent.mkdir(parents=True, exist_ok=True)
    rows = 0
    first: str | None = None
    last: str | None = None
    with target.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.writer(handle, lineterminator="\n")
        writer.writerow(spec.columns)
        for timestamp, values in zip(frame.index, frame.to_numpy(dtype=float)):
            stamp = pd.Timestamp(timestamp).strftime(TIMESTAMP_FORMAT)
            if first is None:
                first = stamp
            last = stamp
            writer.writerow([stamp, *(f"{value:.{FLOAT_DECIMALS}f}" for value in values)])
            rows += 1
    if rows == 0:
        raise ValueError(f"{spec.dataset}: reference series is empty, refusing to write {target.name}")
    return {
        "dataset": spec.dataset,
        "file": str(target),
        "rows": rows,
        "start": first,
        "end": last,
        "columns": spec.columns,
        "target_variable": spec.target_variable,
        "unit": spec.target_unit,
        "dataset_kind": spec.dataset_kind,
    }


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Export the reference series as measurement-service import CSVs.",
        epilog=(
            "Import hint: datasetKind/unit/targetVariable per file -> "
            + "; ".join(
                f"{spec.filename}: {spec.dataset_kind}, target='{spec.target_variable}', unit='{spec.target_unit}'"
                for spec in EXPORT_SPECS.values()
            )
        ),
    )
    selection = parser.add_mutually_exclusive_group()
    selection.add_argument(
        "--dataset",
        action="append",
        choices=sorted(EXPORT_SPECS),
        metavar="DATASET",
        help="dataset to export (repeatable): %(choices)s",
    )
    selection.add_argument("--all", action="store_true", help="export every dataset (default)")
    parser.add_argument("--out", type=Path, default=Path("."), help="output directory (default: .)")
    return parser


def main(argv: Sequence[str] | None = None) -> int:
    args = build_parser().parse_args(list(argv) if argv is not None else None)
    datasets = sorted(EXPORT_SPECS) if args.all or not args.dataset else list(dict.fromkeys(args.dataset))
    summaries: List[Dict[str, object]] = []
    failures: List[str] = []
    for dataset in datasets:
        try:
            summary = export_dataset(dataset, args.out)
        except (FileNotFoundError, ValueError, OSError) as exc:
            failures.append(f"{dataset}: {exc}")
            print(f"[export] {dataset}: FAILED - {exc}", file=sys.stderr)
            continue
        summaries.append(summary)
        print(
            f"[export] {dataset}: {summary['rows']} rows {summary['start']} -> {summary['end']} "
            f"-> {summary['file']}"
        )
        print(
            f"         import with datasetKind={summary['dataset_kind']} "
            f"targetVariable='{summary['target_variable']}' unit='{summary['unit']}'"
        )
    print(f"[export] {len(summaries)} file(s) written to {args.out.resolve()}")
    if failures:
        print(f"[export] {len(failures)} dataset(s) missing; nothing else to do.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":  # pragma: no cover
    sys.exit(main())
