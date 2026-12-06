package com.aquasmart.common.error;

import java.util.Map;

/**
 * A file-based import request is rejected (HTTP 422). The {@code details}
 * payload always contains {@code "violations": [ {line, field, message}, ... ]}
 * so the caller can point the user at the exact row.
 */
public class InvalidImportException extends ApiException {

    private final Map<String, Object> details;

    public InvalidImportException(String message, Map<String, Object> details) {
        super(422, "INVALID_IMPORT", message);
        this.details = details == null ? Map.of() : Map.copyOf(details);
    }

    public Map<String, Object> getDetails() {
        return details;
    }
}
