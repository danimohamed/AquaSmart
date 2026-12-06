package com.aquasmart.common.error;

import java.util.Map;

/**
 * The request is syntactically valid but violates a business rule (HTTP 409).
 * {@code details} carries structured context such as the list of broken
 * constraints or the missing prerequisites.
 */
public class BusinessRuleException extends ApiException {

    private final Map<String, Object> details;

    public BusinessRuleException(String code, String message) {
        this(code, message, Map.of());
    }

    public BusinessRuleException(String code, String message, Map<String, Object> details) {
        super(409, code, message);
        this.details = details == null ? Map.of() : Map.copyOf(details);
    }

    public Map<String, Object> getDetails() {
        return details;
    }
}
