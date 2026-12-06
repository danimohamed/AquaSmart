"""Dataset descriptors and per-dataset feature contracts.

The three datasets are **never merged**: their physical meaning differs
(meteorological proxy vs hydrological observation vs real water consumption).
The feature order is part of the model contract: the scaler statistics and the
network input weights were fitted on exactly this order.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Dict, List

# Canonical feature order = ``config.features`` in config/config.yaml, which is
# also the order stored in every ``results*/metrics/results_seq*.json`` file.
DATASET_FEATURES: Dict[str, List[str]] = {
    "jena": ["T (degC)", "Tdew (degC)", "rh (%)", "VPmax (mbar)", "VPact (mbar)", "sh (g/kg)", "p (mbar)"],
    "usgs": ["Discharge (ft3/s)", "Water temp (degC)", "Specific conductance (uS/cm)"],
    "instructor": ["Consumption", "Temperature", "Rain", "Sun"],
}

FEATURE_UNITS: Dict[str, Dict[str, str]] = {
    "jena": {
        "T (degC)": "degC",
        "Tdew (degC)": "degC",
        "rh (%)": "%",
        "VPmax (mbar)": "mbar",
        "VPact (mbar)": "mbar",
        "sh (g/kg)": "g/kg",
        "p (mbar)": "mbar",
    },
    "usgs": {
        "Discharge (ft3/s)": "ft3/s",
        "Water temp (degC)": "degC",
        "Specific conductance (uS/cm)": "uS/cm",
    },
    "instructor": {
        "Consumption": "m3/h",
        "Temperature": "degC",
        "Rain": "mm/h",
        "Sun": "h/h",
    },
}

TARGETS: Dict[str, str] = {
    "jena": "T (degC)",
    "usgs": "Discharge (ft3/s)",
    "instructor": "Consumption",
}

TARGET_UNITS: Dict[str, str] = {"jena": "degC", "usgs": "ft3/s", "instructor": "m3/h"}

# Native processing resolution of each dataset (Jena is aggregated 10min -> 1h
# by ``src/data/preprocessing.resample_series``; USGS is daily; KIT is hourly).
STEP_MINUTES: Dict[str, float] = {"jena": 60.0, "usgs": 1440.0, "instructor": 60.0}

FREQUENCY_LABELS: Dict[str, str] = {"jena": "1h", "usgs": "1D", "instructor": "1h"}


@dataclass(frozen=True)
class DatasetDescriptor:
    key: str
    name: str
    kind: str
    is_proxy: bool
    is_water_consumption: bool
    unit: str
    target: str
    target_unit: str
    step_minutes: float
    frequency: str
    features: List[str]
    feature_units: Dict[str, str]
    source_url: str
    citation: str = ""
    doi: str = ""
    licence: str = ""
    notes: str = field(default="")

    def as_dict(self) -> dict:
        return {
            "key": self.key,
            "name": self.name,
            "kind": self.kind,
            "is_proxy": self.is_proxy,
            "is_water_consumption": self.is_water_consumption,
            "unit": self.unit,
            "target": self.target,
            "target_unit": self.target_unit,
            "step_minutes": self.step_minutes,
            "frequency": self.frequency,
            "features": list(self.features),
            "feature_units": dict(self.feature_units),
            "source_url": self.source_url,
            "citation": self.citation,
            "doi": self.doi,
            "licence": self.licence,
            "notes": self.notes,
        }


def _from_yaml_config() -> Dict[str, DatasetDescriptor] | None:
    """Best-effort enrichment from ``config/config.yaml`` (optional)."""
    try:
        from .paths import import_research_module

        cfg = import_research_module("src.utils").get_config()
    except Exception:  # research code or config unavailable (e.g. in container)
        return None
    datasets = cfg.get("datasets", {})
    out: Dict[str, DatasetDescriptor] = {}
    for key, base in _builtin_descriptors().items():
        section = datasets.get(key, {}) or {}
        out[key] = DatasetDescriptor(
            key=key,
            name=section.get("name", base.name),
            kind=section.get("kind", base.kind),
            is_proxy=base.is_proxy,
            is_water_consumption=base.is_water_consumption,
            unit=base.unit,
            target=base.target,
            target_unit=base.target_unit,
            step_minutes=base.step_minutes,
            frequency=base.frequency,
            features=list(base.features),
            feature_units=dict(base.feature_units),
            source_url=section.get("source_url", base.source_url),
            citation=section.get("citation", base.citation) or "",
            doi=section.get("doi", base.doi) or "",
            licence=section.get("license", base.licence) or "",
            notes=base.notes,
        )
    return out


def _builtin_descriptors() -> Dict[str, DatasetDescriptor]:
    return {
        "jena": DatasetDescriptor(
            key="jena",
            name="Jena Climate (MPI-BGC)",
            kind="meteorological proxy",
            is_proxy=True,
            is_water_consumption=False,
            unit="degC",
            target=TARGETS["jena"],
            target_unit=TARGET_UNITS["jena"],
            step_minutes=STEP_MINUTES["jena"],
            frequency=FREQUENCY_LABELS["jena"],
            features=list(DATASET_FEATURES["jena"]),
            feature_units=dict(FEATURE_UNITS["jena"]),
            source_url="https://www.bgc-jena.mpg.de/wetter/",
            citation="Jena Climate dataset (Max Planck Institute for Biogeochemistry), Keras time-series example.",
            notes="Reference dataset: weather at the Jena MPI-BGC site. NOT water consumption.",
        ),
        "usgs": DatasetDescriptor(
            key="usgs",
            name="USGS NWIS - Potomac River at Little Falls (01646500)",
            kind="hydrological observation",
            is_proxy=False,
            is_water_consumption=False,
            unit="ft3/s",
            target=TARGETS["usgs"],
            target_unit=TARGET_UNITS["usgs"],
            step_minutes=STEP_MINUTES["usgs"],
            frequency=FREQUENCY_LABELS["usgs"],
            features=list(DATASET_FEATURES["usgs"]),
            feature_units=dict(FEATURE_UNITS["usgs"]),
            source_url="https://waterdata.usgs.gov/nwis/",
            citation="USGS National Water Information System (NWIS), site 01646500, daily values.",
            notes="Daily mean values. The live source is USGS NWIS (same URL used by src/data/usgs.py).",
        ),
        "instructor": DatasetDescriptor(
            key="instructor",
            name="Hourly Water Demand of a Mixed District (KIT / Siemens AG)",
            kind="water consumption (real supply network)",
            is_proxy=False,
            is_water_consumption=True,
            unit="m3",
            target=TARGETS["instructor"],
            target_unit=TARGET_UNITS["instructor"],
            step_minutes=STEP_MINUTES["instructor"],
            frequency=FREQUENCY_LABELS["instructor"],
            features=list(DATASET_FEATURES["instructor"]),
            feature_units=dict(FEATURE_UNITS["instructor"]),
            source_url="https://zenodo.org/records/11045013",
            citation="Hourly Water Demand of a Mixed District Recorded by Supplier. Zenodo.",
            doi="10.5281/zenodo.11045013",
            licence="CC-BY-4.0",
            notes="Only dataset whose physical meaning is actual water consumption.",
        ),
    }


def dataset_descriptors() -> Dict[str, DatasetDescriptor]:
    enriched = _from_yaml_config()
    return enriched if enriched else _builtin_descriptors()


def dataset_names() -> List[str]:
    return sorted(DATASET_FEATURES)


def feature_names(dataset: str) -> List[str]:
    _check_dataset(dataset)
    return list(DATASET_FEATURES[dataset])


def target_of(dataset: str) -> str:
    _check_dataset(dataset)
    return TARGETS[dataset]


def step_minutes(dataset: str) -> float:
    _check_dataset(dataset)
    return STEP_MINUTES[dataset]


def _check_dataset(dataset: str) -> None:
    if dataset not in DATASET_FEATURES:
        raise KeyError(f"Unknown dataset '{dataset}'. Available: {', '.join(dataset_names())}")


def _format_step(minutes: float) -> str:
    """Human-readable step, e.g. ``60`` -> ``1h``, ``1440`` -> ``1D``."""
    if minutes % 1440 == 0:
        return f"{int(minutes // 1440)}D"
    if minutes % 60 == 0:
        return f"{int(minutes // 60)}h"
    return f"{minutes:g}min"
