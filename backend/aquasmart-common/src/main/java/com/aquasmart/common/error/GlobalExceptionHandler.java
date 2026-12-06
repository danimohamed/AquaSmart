package com.aquasmart.common.error;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Centralised exception handling: every service answers with the same
 * {@link ApiError} JSON body and an HTTP status that reflects the failure.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiError> handleApi(ApiException ex, HttpServletRequest request) {
        Map<String, Object> details = Map.of();
        if (ex instanceof BusinessRuleException bre) {
            details = bre.getDetails();
        } else if (ex instanceof UpstreamServiceException use) {
            details = use.getDetails();
        } else if (ex instanceof ServiceUnavailableException sue) {
            details = sue.getDetails();
        } else if (ex instanceof InvalidImportException iie) {
            details = iie.getDetails();
        }
        if (ex.getStatus() >= 500) {
            log.error("{} {} -> {}", request.getMethod(), request.getRequestURI(), ex.getMessage(), ex);
        } else {
            log.info("{} {} -> {}: {}", request.getMethod(), request.getRequestURI(), ex.getStatus(), ex.getMessage());
        }
        return build(ex.getStatus(), ex.getCode(), ex.getMessage(), request, details, null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        List<ApiError.FieldViolation> violations = ex.getBindingResult().getFieldErrors().stream()
                .map(this::toViolation)
                .toList();
        String message = "Request validation failed: " + violations.stream()
                .map(v -> v.field() + " " + v.message())
                .collect(Collectors.joining("; "));
        return build(400, "VALIDATION_ERROR", message, request, null, violations);
    }

    @ExceptionHandler(InvalidQueryException.class)
    public ResponseEntity<ApiError> handleInvalidQuery(InvalidQueryException ex, HttpServletRequest request) {
        return build(400, "INVALID_QUERY", ex.getMessage(), request, null, null);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiError> handleMissingParam(MissingServletRequestParameterException ex,
                                                       HttpServletRequest request) {
        return build(400, "MISSING_PARAMETER",
                "Required parameter '" + ex.getParameterName() + "' is missing", request, null, null);
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiError> handleMissingPart(MissingServletRequestPartException ex,
                                                      HttpServletRequest request) {
        return build(400, "MISSING_PART", "Required part '" + ex.getRequestPartName() + "' is missing",
                request, null, null);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException ex,
                                                       HttpServletRequest request) {
        String expected = ex.getRequiredType() == null ? "the expected type" : ex.getRequiredType().getSimpleName();
        return build(400, "INVALID_PARAMETER_TYPE",
                "Parameter '" + ex.getName() + "' must be a valid " + expected, request, null, null);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadable(HttpMessageNotReadableException ex,
                                                     HttpServletRequest request) {
        return build(400, "MALFORMED_REQUEST_BODY",
                "The request body is missing or is not valid JSON", request, null, null);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> handleTooLarge(MaxUploadSizeExceededException ex, HttpServletRequest request) {
        return build(413, "PAYLOAD_TOO_LARGE",
                "The uploaded file exceeds the configured maximum size", request, null, null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> handleMethod(HttpRequestMethodNotSupportedException ex,
                                                 HttpServletRequest request) {
        return build(405, "METHOD_NOT_ALLOWED", ex.getMessage(), request, null, null);
    }

    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<ApiError> handleNoHandler(NoHandlerFoundException ex, HttpServletRequest request) {
        return build(404, "NOT_FOUND", "No endpoint " + ex.getHttpMethod() + " " + ex.getRequestURL(),
                request, null, null);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleIntegrity(DataIntegrityViolationException ex,
                                                    HttpServletRequest request) {
        log.warn("Data integrity violation on {} {}: {}", request.getMethod(), request.getRequestURI(),
                ex.getMostSpecificCause().getMessage());
        Map<String, Object> details = Map.of("cause",
                String.valueOf(ex.getMostSpecificCause().getMessage()));
        return build(409, "DATA_INTEGRITY_VIOLATION",
                "The request conflicts with existing data (unique or foreign-key constraint)", request, details, null);
    }

    @ExceptionHandler(org.springframework.security.core.AuthenticationException.class)
    public ResponseEntity<ApiError> handleAuthentication(
            org.springframework.security.core.AuthenticationException ex, HttpServletRequest request) {
        return build(401, "UNAUTHORIZED", String.valueOf(ex.getMessage()), request, null, null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        return build(403, "ACCESS_DENIED", "You are not allowed to perform this operation", request, null, null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex, HttpServletRequest request) {
        if (ex instanceof org.springframework.security.core.AuthenticationException) {
            return build(401, "UNAUTHORIZED", ex.getMessage(), request, null, null);
        }
        log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), ex);
        return build(500, "INTERNAL_ERROR", "Unexpected server error", request, null, null);
    }

    private ApiError.FieldViolation toViolation(FieldError fieldError) {
        Object rejected = fieldError.isBindingFailure() ? fieldError.getRejectedValue() : null;
        return new ApiError.FieldViolation(fieldError.getField(), fieldError.getDefaultMessage(), rejected);
    }

    private ResponseEntity<ApiError> build(int status, String code, String message, HttpServletRequest request,
                                           Map<String, Object> details,
                                           List<ApiError.FieldViolation> violations) {
        Map<String, Object> safeDetails = details == null ? null : new LinkedHashMap<>(details);
        if (safeDetails != null && safeDetails.isEmpty()) {
            safeDetails = null;
        }
        ApiError body = new ApiError(Instant.now(), status, HttpStatus.valueOf(status).getReasonPhrase(),
                code, message, request == null ? null : request.getRequestURI(), safeDetails, violations);
        return ResponseEntity.status(status).body(body);
    }
}
