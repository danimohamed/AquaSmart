"""Optional live USGS data for ``reference_source="live"`` predictions.

Only the USGS dataset has a public live feed; Jena (research proxy) and the KIT
water-consumption dataset are historical snapshots with **no live source**.

The fetch mirrors ``src/data/usgs.py`` exactly:

* same NWIS daily-values endpoint and query (``_fetch_parameter``):
  ``https://waterservices.usgs.gov/nwis/dv/?format=rdb&sites=<site>``
  ``&startDT=<day after the last snapshot row>&endDT=<today>``
  ``&parameterCd=00060,00010,00095&siteStatus=all``
* same parsing (``parse_rdb`` + ``_to_value_frame`` from the research code when
  available, a byte-compatible local fallback otherwise), daily **mean**
  statistic (``00003``) preferred for every parameter.

The merged (snapshot + live) frame is cached on disk as
``<cache dir>/usgs_live.parquet`` plus a ``.meta.json``. The cache is reused for
``AQUASMART_LIVE_CACHE_TTL_MINUTES`` (default 720). Network problems never raise
to the caller: :func:`live_usgs_frame` returns a result object that records the
failure so the API can fall back to the cached/snapshot series.
"""
from __future__ import annotations

import datetime as dt
import io
import json
import re
import time
import urllib.error
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Callable, Dict, List, Optional, Sequence, Tuple

import pandas as pd

from . import config
from .errors import OnlineDataFailed

NWIS_DAILY_URL = "https://waterservices.usgs.gov/nwis/dv/"  # same endpoint as src/data/usgs.py
DEFAULT_SITE_ID = "01646500"
PARAMETER_CODES: Tuple[str, ...] = ("00060", "00010", "00095")
COLUMN_NAMES = {
    "00060": "Discharge (ft3/s)",
    "00010": "Water temp (degC)",
    "00095": "Specific conductance (uS/cm)",
}
# Multi-parameter daily-values columns are named ``<site>_<parameter>_<statistic>``
# (``01646500_00060_00003``); a numeric leading index is also tolerated.
_VALUE_COLUMN = re.compile(r"^(?:\d+_)?(\d{5})_(\d{5})_(\d{3})$")
_USER_AGENT = "AquaSmart/1.0 (ai-inference)"

# Injectable HTTP layer: receives the full URL + timeout, returns the RDB text.
# Tests monkeypatch this (the module attribute) or pass ``fetch=`` explicitly.
FetchFn = Callable[[str, float], str]


# ---------------------------------------------------------------------------
# Result type
# ---------------------------------------------------------------------------
@dataclass
class LiveResult:
    """Outcome of a live request; ``frame`` is the series to predict on."""

    frame: pd.DataFrame
    source: str                                   # "live" | "fallback"
    rows_added: int = 0
    cache_age_minutes: Optional[float] = None
    warning: Optional[str] = None
    cache_hit: bool = False
    fetched_at: Optional[str] = None
    request_url: Optional[str] = None

    @property
    def ok(self) -> bool:
        return self.source == "live"


# ---------------------------------------------------------------------------
# Parsing (research implementation first, local fallback second)
# ---------------------------------------------------------------------------
def _parse_rdb(text: str) -> pd.DataFrame:
    cleaned = "\n".join(line for line in text.splitlines() if not line.startswith("#"))
    if not cleaned.strip():
        raise OnlineDataFailed("USGS returned an empty response (no data lines).")
    frame = pd.read_csv(io.StringIO(cleaned), sep="\t", dtype=str)
    if frame.empty:
        raise OnlineDataFailed("USGS response has no data rows.")
    first_col = frame.columns[0]
    is_format_row = frame[first_col].astype(str).str.match(r"^\d+[sdn]$")
    return frame.loc[~is_format_row].reset_index(drop=True)


def _series_for_parameter(raw: pd.DataFrame, parameter: str) -> pd.Series:
    """Extract one parameter from a multi-parameter RDB (daily mean preferred).

    Used only when the research parser is unavailable, but it accepts the same
    column layouts (``<field_no>_<site>_<param>`` or ``<site>_<param>_<stat>``).
    """
    date_col = next((c for c in raw.columns if "datetime" in c.lower()), None)
    if date_col is None:
        raise OnlineDataFailed(f"No datetime column in USGS response for parameter {parameter}")
    mean_candidates, other_candidates = [], []
    for col in raw.columns:
        name = str(col)
        parts = name.split("_")
        if parameter not in parts or len(parts) < 3:
            continue
        match = _VALUE_COLUMN.match(name)
        if match and match.group(2) == parameter:
            (mean_candidates if match.group(3) == "00003" else other_candidates).append(name)
        elif not name.endswith("_cd"):
            other_candidates.append(name)
    if not mean_candidates and not other_candidates:
        raise OnlineDataFailed(f"No value column for parameter {parameter}: {list(raw.columns)}")
    chosen = (mean_candidates or other_candidates)[0]
    values = pd.to_numeric(raw[chosen].replace({"": None}), errors="coerce")
    dates = pd.to_datetime(raw[date_col], errors="coerce").dt.normalize()
    series = pd.Series(values.to_numpy(dtype=float), index=pd.DatetimeIndex(dates.to_numpy())).dropna()
    if series.empty:
        raise OnlineDataFailed(f"Parameter {parameter} has no valid values (column {chosen}).")
    return series[~series.index.duplicated(keep="first")].sort_index()


def _parser_bundle() -> Tuple[Callable[[str], pd.DataFrame], Callable[[pd.DataFrame, str], pd.Series],
                              str, List[str]]:
    """``(parse_rdb, to_value_frame, site_id, parameter codes)`` from the research config."""
    site_id, codes = DEFAULT_SITE_ID, list(PARAMETER_CODES)
    try:
        from .paths import import_research_module

        usgs = import_research_module("src.data.usgs")
        cfg = import_research_module("src.utils").get_config()
        usgs_cfg = cfg["datasets"]["usgs"]
        site_id = str(usgs_cfg["site_id"])
        codes = [str(code) for code in usgs_cfg["parameters"].values()]
        return usgs.parse_rdb, usgs._to_value_frame, site_id, codes  # noqa: SLF001 - same project
    except RuntimeError:  # research code absent (container): local equivalent
        return _parse_rdb, _series_for_parameter, site_id, codes


# ---------------------------------------------------------------------------
# HTTP
# ---------------------------------------------------------------------------
def http_fetch_text(url: str, timeout: float, attempts: int = 2) -> str:
    """Fetch a URL with one quick retry on a *connection* failure only.

    A read timeout is not retried: the network is slow, not broken, and retrying
    would double the user-visible latency. A single stalled request is bounded
    by ``timeout``.
    """
    for attempt in range(attempts):
        request = urllib.request.Request(url, headers={"User-Agent": _USER_AGENT})
        try:
            with urllib.request.urlopen(request, timeout=timeout) as response:
                return response.read().decode("utf-8", errors="replace")
        except urllib.error.URLError as exc:
            reason = getattr(exc, "reason", exc)
            retryable = isinstance(reason, (ConnectionError, ConnectionResetError)) or \
                "reset" in str(reason).lower() or "refused" in str(reason).lower()
            if not retryable or attempt + 1 >= attempts:
                raise OnlineDataFailed(f"USGS NWIS is unreachable ({reason})") from exc
            time.sleep(0.25)
        except (TimeoutError, OSError) as exc:
            raise OnlineDataFailed(f"USGS NWIS request failed ({exc})") from exc
    raise OnlineDataFailed("USGS NWIS is unreachable")


def build_url(site_id: str, start: str, end: str, codes: Sequence[str]) -> str:
    """Same query layout as ``src/data/usgs.py::_fetch_parameter`` (multi-parameter)."""
    return (
        f"{NWIS_DAILY_URL}?format=rdb&sites={site_id}"
        f"&startDT={start}&endDT={end}&parameterCd={','.join(codes)}&siteStatus=all"
    )


def parse_live_response(text: str, codes: Sequence[str], features: Sequence[str]) -> pd.DataFrame:
    """Parse one multi-parameter RDB response into a daily frame."""
    parse, extract, _, _ = _parser_bundle()
    raw = parse(text)
    series: Dict[str, pd.Series] = {}
    for code in codes:
        name = COLUMN_NAMES.get(code, code)
        if name not in features:
            continue
        try:
            series[name] = extract(raw, code)
        except OnlineDataFailed:
            raise
        except Exception as exc:  # noqa: BLE001 - USGSError from the research parser
            raise OnlineDataFailed(f"USGS parameter {code} could not be parsed: {exc}") from exc
    if not series:
        raise OnlineDataFailed(f"USGS response contained none of the expected parameters {list(codes)}")
    frame = pd.DataFrame(series).sort_index()
    frame.index = pd.DatetimeIndex(frame.index).tz_localize(None).normalize()
    frame.index.name = "timestamp"
    return frame


# ---------------------------------------------------------------------------
# Merging (same rule as src/data/registry.load_usgs: ffill + dropna)
# ---------------------------------------------------------------------------
def merge_live(reference: pd.DataFrame, live: pd.DataFrame, features: Sequence[str]) -> pd.DataFrame:
    """Append live rows after the snapshot end and apply ``ffill().dropna()``.

    Mirrors ``load_usgs`` (``ffill`` then ``dropna``) so an unreported driver on
    the latest day is carried forward exactly as during training. Only the live
    segment is filled; the snapshot head is never altered.
    """
    if live is None or live.empty:
        return reference
    missing = [c for c in features if c not in live.columns]
    if missing:
        raise OnlineDataFailed(f"Live USGS frame lacks columns {missing}")
    live = live[list(features)].loc[lambda df: df.index > reference.index[-1]]
    if live.empty:
        return reference
    merged = pd.concat([reference[list(features)], live]).sort_index()
    merged = merged[~merged.index.duplicated(keep="last")]
    calendar = pd.date_range(merged.index[0], merged.index[-1], freq="D")
    complete = merged.reindex(calendar)
    complete.index = complete.index.copy()
    complete.index.name = reference.index.name
    complete.index.freq = reference.index.freq
    live_start = live.index[0]
    complete.loc[live_start:] = complete.loc[live_start:].ffill()
    return complete.dropna()


# ---------------------------------------------------------------------------
# Disk cache
# ---------------------------------------------------------------------------
def cache_paths() -> Tuple[Path, Path]:
    directory = config.settings().live_cache_dir
    return directory / "usgs_live.parquet", directory / "usgs_live.meta.json"


def cache_age_minutes() -> Optional[float]:
    path, _ = cache_paths()
    if not path.exists():
        return None
    return max(0.0, (time.time() - path.stat().st_mtime) / 60.0)


def read_cache() -> Optional[pd.DataFrame]:
    path, _ = cache_paths()
    if not path.exists():
        return None
    try:
        return pd.read_parquet(path)
    except Exception:  # noqa: BLE001 - a corrupt cache is simply ignored
        return None


def _write_cache(frame: pd.DataFrame, meta: Dict[str, object]) -> None:
    path, meta_path = cache_paths()
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(path.name + ".tmp")
    frame.to_parquet(tmp)
    tmp.replace(path)
    meta_path.write_text(json.dumps(meta, indent=2, ensure_ascii=False), encoding="utf-8")


def clear_cache() -> None:
    for path in cache_paths():
        path.unlink(missing_ok=True)


def _rows_added(reference: pd.DataFrame, frame: Optional[pd.DataFrame]) -> int:
    if frame is None or frame.empty:
        return 0
    return int((frame.index > reference.index[-1]).sum())


# ---------------------------------------------------------------------------
# Orchestration
# ---------------------------------------------------------------------------
def live_usgs_frame(
    reference: pd.DataFrame,
    features: Sequence[str],
    *,
    fetch: Optional[FetchFn] = None,
    today: Optional[dt.date] = None,
) -> LiveResult:
    """Return the snapshot, or snapshot + live rows when the feed is usable.

    * fresh cache (age <= ``AQUASMART_LIVE_CACHE_TTL_MINUTES``) -> reused, no network;
    * otherwise fetch from NWIS, merge, and refresh the cache;
    * on any failure -> the cached merged frame when present, else the snapshot,
      with ``source="fallback"`` and a human-readable ``warning``.
    """
    settings = config.settings()
    reference_end = reference.index[-1]
    stale_age = cache_age_minutes()

    if not settings.allow_online_data:
        cached = read_cache()
        frame = cached if cached is not None else reference
        return LiveResult(
            frame=frame,
            source="fallback",
            rows_added=_rows_added(reference, cached),
            cache_age_minutes=round(stale_age, 3) if cached is not None and stale_age is not None else None,
            cache_hit=cached is not None,
            warning="live data disabled (AQUASMART_ALLOW_ONLINE_DATA=false); serving "
                    + ("the cached live series" if cached is not None else "the snapshot series"),
        )

    cached = read_cache()
    if cached is not None and stale_age is not None and stale_age <= settings.live_cache_ttl_minutes:
        return LiveResult(
            frame=cached, source="live", rows_added=_rows_added(reference, cached),
            cache_age_minutes=round(stale_age, 3), cache_hit=True,
        )

    _, _, site_id, codes = _parser_bundle()
    start = (reference_end + pd.Timedelta(days=1)).strftime("%Y-%m-%d")
    end = (today or dt.datetime.now(dt.timezone.utc).date()).isoformat()
    if start > end:
        if cached is not None:
            return LiveResult(frame=cached, source="live", rows_added=_rows_added(reference, cached),
                              cache_age_minutes=round(stale_age, 3) if stale_age is not None else None,
                              cache_hit=True)
        return LiveResult(frame=reference, source="fallback", rows_added=0,
                          warning="no USGS dates after the snapshot end yet; serving the snapshot series")

    url = build_url(site_id, start, end, codes)
    try:
        text = (fetch or http_fetch_text)(url, settings.live_usgs_timeout_s)
        live = parse_live_response(text, codes, features)
        merged = merge_live(reference, live, features)
        if merged.index[-1] <= reference_end:
            raise OnlineDataFailed("USGS returned no observation after the snapshot end")
    except Exception as exc:  # noqa: BLE001 - a network problem must never fail the request
        frame = cached if cached is not None else reference
        return LiveResult(
            frame=frame, source="fallback", rows_added=_rows_added(reference, cached),
            cache_age_minutes=round(stale_age, 3) if cached is not None and stale_age is not None else None,
            cache_hit=cached is not None, request_url=url,
            warning=f"live USGS fetch failed ({exc}); "
                    + ("using the cached live series" if cached is not None else "using the snapshot series"),
        )

    stamp = dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds")
    _write_cache(merged, {
        "fetched_at": stamp, "site_id": site_id, "parameters": list(codes),
        "request_start": start, "request_end": end, "source_url": url,
        "snapshot_end": reference_end.isoformat(), "rows": int(len(merged)),
        "live_rows_added": _rows_added(reference, merged),
    })
    return LiveResult(frame=merged, source="live", rows_added=_rows_added(reference, merged),
                      cache_age_minutes=0.0, cache_hit=False, fetched_at=stamp, request_url=url)


def live_source_description(dataset: str) -> Dict[str, object]:
    """Live-feed availability metadata for ``GET /reference/{dataset}``."""
    if dataset != "usgs":
        reason = ("meteorological research proxy without an operational feed" if dataset == "jena"
                  else "historical KIT/Siemens water-consumption snapshot without an operational feed")
        return {"available": False, "kind": "none", "reason": f"'{dataset}' is a {reason}; snapshot only."}
    settings = config.settings()
    available = bool(settings.allow_online_data)
    return {
        "available": available,
        "kind": "usgs_nwis_daily",
        "provider": "USGS NWIS daily values",
        "site_id": DEFAULT_SITE_ID,
        "endpoint": NWIS_DAILY_URL,
        "parameters": list(PARAMETER_CODES),
        "cache_max_age_minutes": settings.live_cache_ttl_minutes,
        "note": None if available else "disabled by AQUASMART_ALLOW_ONLINE_DATA=false",
    }
