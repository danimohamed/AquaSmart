package com.aquasmart.common.error;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * The single JSON error body returned by every AquaSmart service:
 *
 * <pre>{@code
 * {
 *   "timestamp": "2026-12-03T20:00:00Z",
 *   "status": 422,
 *   "error": "Unprocessable Entity",
 *   "code": "INVALID_IMPORT",
 *   "message": "2 violations found in the uploaded file",
 *   "path": "/api/data/import",
 *   "details": {"violations": [...]}
 * }
 * }</pre>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String code,
        String message,
        String path,
        Map<String, Object> details,
        List<FieldViolation> violations) {

    public record FieldViolation(String field, String message, Object rejectedValue) {
    }
}
