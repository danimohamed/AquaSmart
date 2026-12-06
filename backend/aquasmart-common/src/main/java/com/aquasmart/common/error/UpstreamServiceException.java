package com.aquasmart.common.error;

import java.util.Map;

/**
 * An upstream service answered with an error or an invalid payload (HTTP 502).
 */
public class UpstreamServiceException extends ApiException {

    private final Map<String, Object> details;

    public UpstreamServiceException(String message, Throwable cause) {
        this("UPSTREAM_SERVICE_ERROR", message, Map.of(), cause);
    }

    public UpstreamServiceException(String code, String message, Map<String, Object> details, Throwable cause) {
        super(502, code, message, cause);
        this.details = details == null ? Map.of() : Map.copyOf(details);
    }

    public Map<String, Object> getDetails() {
        return details;
    }
}
