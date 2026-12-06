"""Typed errors mapped to a consistent JSON error body by the API layer."""
from __future__ import annotations

from typing import Any, Dict, Optional


class ServiceError(Exception):
    """Base class for every *expected* service failure.

    ``code`` is a stable machine-readable identifier; ``status`` is the HTTP
    status returned to the client; ``details`` may carry structured context
    (candidates, per-field messages, ...).
    """

    status: int = 500
    code: str = "internal_error"

    def __init__(self, message: str, *, code: str | None = None, status: int | None = None,
                 details: Optional[Dict[str, Any] | list] = None) -> None:
        super().__init__(message)
        self.message = message
        if code is not None:
            self.code = code
        if status is not None:
            self.status = status
        self.details = details or {}

    def to_payload(self, timestamp: str) -> Dict[str, Any]:
        return {
            "timestamp": timestamp,
            "status": self.status,
            "error": _HTTP_REASON.get(self.status, "Error"),
            "code": self.code,
            "message": self.message,
            "details": self.details,
        }


class RegistryNotFound(ServiceError):
    status = 503
    code = "registry_not_found"


class ModelNotFound(ServiceError):
    status = 404
    code = "model_not_found"


class AmbiguousModel(ServiceError):
    status = 400
    code = "ambiguous_model"


class InvalidInput(ServiceError):
    status = 422
    code = "invalid_input"


class DatasetMismatch(ServiceError):
    status = 400
    code = "dataset_mismatch"


class ReferenceUnavailable(ServiceError):
    status = 404
    code = "reference_unavailable"


class OnlineDataDisabled(ServiceError):
    status = 503
    code = "online_data_disabled"


class OnlineDataFailed(ServiceError):
    status = 502
    code = "online_data_failed"


class ArtifactCorrupted(ServiceError):
    status = 500
    code = "artifact_corrupted"


class RequestTimeout(ServiceError):
    status = 408
    code = "request_timeout"


_HTTP_REASON = {
    400: "Bad Request",
    404: "Not Found",
    408: "Request Timeout",
    422: "Unprocessable Entity",
    500: "Internal Server Error",
    502: "Bad Gateway",
    503: "Service Unavailable",
}
