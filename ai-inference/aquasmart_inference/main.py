"""FastAPI application for the AquaSmart ai-inference service.

Endpoints
---------
* ``GET  /health``           liveness/readiness with registry + artifact status
* ``GET  /models``           compact list of servable models
* ``GET  /models/{name_or_id}`` full entry (id, or name + ?dataset=&sequence_length=)
* ``POST /predict``          one-step forecast from explicit history or reference data

Error contract: every expected failure returns
``{timestamp, status, error, code, message, details}``.
"""
from __future__ import annotations

import datetime as dt
import logging
import time
from typing import Any, Dict, List, Optional

from fastapi import Body, FastAPI, Query, Request
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field
from starlette.concurrency import run_in_threadpool

from . import SERVICE_NAME, __version__
from .config import settings
from .errors import AmbiguousModel, DatasetMismatch, InvalidInput, ServiceError
from .preprocessing import check_feature_order, history_from_arrays, history_from_rows
from .service import InferenceService, get_service

logger = logging.getLogger("aquasmart.ai_inference")

TAGS = [
    {"name": "ops", "description": "Liveness, readiness and service metadata."},
    {"name": "catalog", "description": "Servable models and their metadata."},
    {"name": "forecast", "description": "One-step-ahead predictions."},
]

DESCRIPTION = """
AquaSmart **ai-inference** microservice.

Serves the LSTM/TCN forecasters trained by the AquaSmart research pipeline
(`src/`) with a pure-numpy runtime. Every prediction is a **one-step-ahead**
forecast: the value at `history.last_timestamp + step`. Three datasets are
served *independently* and never mixed:

| dataset | kind | target | step | reference snapshot |
|---|---|---|---|---|
| `jena` | meteorological proxy | `T (degC)` | 1 h | 2009-01-01 -> 2017-01-01 |
| `usgs` | hydrological observation | `Discharge (ft3/s)` | 1 day | 2010-01-01 -> 2019-12-31 |
| `instructor` | **water consumption** (KIT) | `Consumption` | 1 h | 2016-01-01 -> 2021-04-01 23:00 |

`POST /predict` accepts either an explicit history window (`history` or
`timestamps` + `values`) or `use_reference_history: true`, which takes the last
`sequence_length` reference rows (optionally before `before_timestamp`, and for
USGS optionally extended with live NWIS daily values via
`reference_source: "live"`).
"""


class TimelineEntry(BaseModel):
    model_config = ConfigDict(extra="forbid")
    timestamp: str = Field(..., description="ISO-8601 instant of this observation", examples=["2019-12-30T00:00:00"])
    features: Dict[str, float] = Field(..., description="Feature name -> value, in any key order")


class PredictRequest(BaseModel):
    model_config = ConfigDict(
        extra="forbid",
        json_schema_extra={
            "examples": [
                {
                    "model_id": "tcn-instructor-seq48-v1",
                    "use_reference_history": True,
                },
                {
                    "model_id": "lstm-usgs-seq48-v1",
                    "timestamps": ["2019-12-20T00:00:00", "... 47 more daily timestamps ..."],
                    "values": [[6000.0, 4.2, 380.0], "..."],
                },
            ]
        },
    )

    model_id: str = Field(..., description="Registry id, e.g. `tcn-instructor-seq48-v1`")
    history: Optional[List[TimelineEntry]] = Field(
        default=None,
        description="Ordered observations ending at the last known instant (inclusive).",
    )
    timestamps: Optional[List[str]] = Field(default=None, description="Parallel-array form: timestamps (ISO-8601)")
    values: Optional[List[List[float]]] = Field(
        default=None,
        description="Parallel-array form: rows of feature values **in the model's feature order** "
        "(feature names are not available in this form, so the order must match the registry).",
    )
    features: Optional[List[str]] = Field(
        default=None,
        description="Optional explicit feature order for `values` (rejected unless it equals the model contract).",
    )
    use_reference_history: bool = Field(
        default=False,
        description="Use the last `sequence_length` rows of the reference series instead of a supplied history.",
    )
    before_timestamp: Optional[str] = Field(
        default=None,
        description="With `use_reference_history`: use only reference rows strictly before this instant.",
    )
    reference_source: str = Field(
        default="snapshot",
        pattern="^(snapshot|live)$",
        description="`snapshot` = bundled reference; `live` = snapshot extended with live USGS NWIS daily "
        "values (USGS only). If the feed is unreachable the cached/snapshot series is used and the response "
        "reports `history_source: \"fallback\"` plus `live_warning`.",
    )
    dataset: Optional[str] = Field(
        default=None,
        description="Safety guard: if provided it must equal the model's dataset, otherwise the request is rejected.",
    )


def _now_iso() -> str:
    return dt.datetime.now(dt.timezone.utc).isoformat(timespec="milliseconds")


def _error(status: int, code: str, message: str, details: Any = None) -> JSONResponse:
    return JSONResponse(
        status_code=status,
        content={
            "timestamp": _now_iso(),
            "status": status,
            "error": {400: "Bad Request", 404: "Not Found", 405: "Method Not Allowed",
                      408: "Request Timeout", 422: "Unprocessable Entity",
                      500: "Internal Server Error", 502: "Bad Gateway",
                      503: "Service Unavailable"}.get(status, "Error"),
            "code": code,
            "message": message,
            "details": details or {},
        },
    )


def create_app(service: InferenceService | None = None) -> FastAPI:
    app = FastAPI(
        title="AquaSmart AI Inference",
        version=__version__,
        description=DESCRIPTION,
        openapi_tags=TAGS,
        docs_url="/docs",
        redoc_url="/redoc",
    )
    app.add_middleware(
        CORSMiddleware,
        allow_origins=["*"],
        allow_methods=["GET", "POST"],
        allow_headers=["*"],
    )
    app.state.service = service or get_service()

    def svc() -> InferenceService:
        return app.state.service

    # -- error handlers -----------------------------------------------------
    @app.exception_handler(ServiceError)
    async def _service_error(_: Request, exc: ServiceError) -> JSONResponse:
        return JSONResponse(status_code=exc.status, content=exc.to_payload(_now_iso()))

    @app.exception_handler(RequestValidationError)
    async def _validation_error(_: Request, exc: RequestValidationError) -> JSONResponse:
        details = [
            {"loc": list(err.get("loc", [])), "msg": err.get("msg"), "type": err.get("type")}
            for err in exc.errors()
        ]
        return _error(422, "request_validation_error", "Request body/parameters failed schema validation.", details)

    @app.middleware("http")
    async def _timeout_guard(request: Request, call_next):
        limit = settings().request_timeout_s
        started = time.monotonic()
        response = await call_next(request)
        elapsed = time.monotonic() - started
        response.headers["X-Process-Time-Ms"] = f"{elapsed * 1000:.1f}"
        if elapsed > limit:
            logger.warning("Request %s %s took %.1f ms (limit %.0f ms)", request.method, request.url.path,
                           elapsed * 1000, limit * 1000)
        return response

    # -- ops ---------------------------------------------------------------
    @app.get("/health", tags=["ops"], summary="Liveness and readiness")
    def health() -> JSONResponse:
        payload: Dict[str, Any] = {
            "status": "ok",
            "models_loaded": 0,
            "models_available": 0,
            "datasets": [],
            "version": __version__,
            "timestamp": _now_iso(),
            "uptime_seconds": round(svc().uptime_seconds, 3),
            "torch_used": False,
            "service": SERVICE_NAME,
        }
        try:
            registry = svc().registry
        except ServiceError as exc:
            payload.update(status="degraded", reason=exc.message, code=exc.code)
            return JSONResponse(status_code=200, content=payload)
        payload["models_available"] = len([e for e in registry.entries if e.get("servable")])
        payload["models_loaded"] = len(svc().runtime.loaded_ids)
        payload["datasets"] = registry.datasets()
        missing = [e["id"] for e in registry.entries
                   if not (settings().models_dir / f"{e['id']}.npz").exists()]
        if missing:
            payload.update(status="degraded", missing_artifacts=missing)
        elif payload["models_available"] == 0:
            payload.update(status="degraded", reason="registry has no servable model")
        return JSONResponse(status_code=200, content=payload)

    @app.get("/datasets", tags=["catalog"], summary="Dataset descriptors and reference timelines")
    def datasets() -> Dict[str, Any]:
        return {"datasets": svc().datasets(), "timestamp": _now_iso()}

    @app.get("/reference/{dataset}", tags=["catalog"],
             summary="Reference metadata for one dataset (frontend system-health page)")
    def reference(dataset: str) -> Dict[str, Any]:
        """Rows, span, feature order and units of the snapshot series plus live availability.

        ``live_source.available`` tells the UI whether ``reference_source=\"live\"``
        is usable (USGS only); ``live_cache`` reports the age of the live cache.
        """
        return svc().reference_info(dataset)

    # -- catalog -----------------------------------------------------------
    @app.get("/models", tags=["catalog"], summary="List servable models")
    def list_models() -> Dict[str, Any]:
        models = svc().models()
        return {"count": len(models), "models": models, "timestamp": _now_iso()}

    @app.get("/models/{name_or_id}", tags=["catalog"],
             summary="Full model entry by id, or by name (+ optional dataset / sequence_length)")
    def model_detail(
        name_or_id: str,
        dataset: Optional[str] = Query(default=None, description="jena | usgs | instructor"),
        sequence_length: Optional[int] = Query(default=None, ge=1, description="e.g. 48"),
    ) -> Dict[str, Any]:
        entry = svc().lookup(name_or_id, dataset, sequence_length)
        if isinstance(entry, list):  # pragma: no cover - lookup raises AmbiguousModel instead
            raise AmbiguousModel(
                f"'{name_or_id}' matches several models.", details={"candidates": entry}
            )
        return entry

    # -- forecast ----------------------------------------------------------
    @app.post("/predict", tags=["forecast"], summary="One-step-ahead prediction")
    async def predict(body: PredictRequest = Body(...)) -> Dict[str, Any]:
        entry = svc().model(body.model_id)
        if body.dataset and body.dataset != entry["dataset"]:
            raise DatasetMismatch(
                f"Model '{entry['id']}' was trained on '{entry['dataset']}', not '{body.dataset}'.",
                details={"model_dataset": entry["dataset"], "received_dataset": body.dataset},
            )
        has_rows = body.history is not None
        has_arrays = body.timestamps is not None or body.values is not None
        if body.use_reference_history and (has_rows or has_arrays):
            raise InvalidInput("use_reference_history cannot be combined with an explicit history.")
        if body.use_reference_history:
            outcome = await run_in_threadpool(
                svc().predict_reference, body.model_id, body.before_timestamp,
                body.reference_source, body.dataset,
            )
            return outcome.to_response()
        if has_rows and has_arrays:
            raise InvalidInput("Provide either `history` or `timestamps`+`values`, not both.")
        if has_rows:
            if body.features is not None:
                check_feature_order(body.features, entry["feature_names"])
            rows = [row.model_dump() for row in body.history or []]
            timestamps, values = history_from_rows(entry["feature_names"], rows)
        elif body.timestamps is not None and body.values is not None:
            if body.features is not None:
                check_feature_order(body.features, entry["feature_names"])
            timestamps, values = history_from_arrays(entry["feature_names"], body.timestamps, body.values)
        else:
            raise InvalidInput(
                "Provide a history (rows or arrays) or set use_reference_history=true.",
                details={"expected_features": entry["feature_names"],
                         "expected_rows": entry["sequence_length"]},
            )
        outcome = await run_in_threadpool(svc().predict_explicit, body.model_id, timestamps, values,
                                          entry["feature_names"])
        return outcome.to_response()

    return app


def _log_startup() -> None:
    cfg = settings()
    logger.info(
        "AquaSmart ai-inference %s | registry=%s | models=%s | reference=%s | online=%s",
        __version__, cfg.registry_path, cfg.models_dir, cfg.reference_dir, cfg.allow_online_data,
    )


app = create_app()
_log_startup()
