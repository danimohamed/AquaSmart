package com.aquasmart.common.error;

/**
 * A query parameter or path segment is malformed (HTTP 400), e.g. an
 * unparsable timestamp or a page size above the allowed maximum.
 */
public class InvalidQueryException extends ApiException {

    public InvalidQueryException(String message) {
        super(400, "INVALID_QUERY", message);
    }
}
