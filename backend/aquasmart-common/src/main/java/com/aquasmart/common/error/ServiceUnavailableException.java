package com.aquasmart.common.error;

import java.util.Map;

/**
 * A dependency that another service needs is unreachable (HTTP 503).
 */
public class ServiceUnavailableException extends ApiException {

    private final Map<String, Object> details;

    public ServiceUnavailableException(String code, String message, Map<String, Object> details) {
        super(503, code, message);
        this.details = details == null ? Map.of() : Map.copyOf(details);
    }

    public Map<String, Object> getDetails() {
        return details;
    }
}
