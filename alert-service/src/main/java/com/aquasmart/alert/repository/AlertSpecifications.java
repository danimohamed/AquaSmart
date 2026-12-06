package com.aquasmart.alert.repository;

import com.aquasmart.alert.domain.Alert;
import com.aquasmart.alert.domain.AlertStatus;
import com.aquasmart.alert.domain.Severity;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.UUID;

/**
 * Filters of {@code GET /api/alerts}.
 */
public final class AlertSpecifications {

    private AlertSpecifications() {
    }

    public static Specification<Alert> withStatus(AlertStatus status) {
        return status == null ? null : (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    public static Specification<Alert> withSeverity(Severity severity) {
        return severity == null ? null : (root, query, cb) -> cb.equal(root.get("severity"), severity);
    }

    public static Specification<Alert> forSeries(UUID seriesId) {
        return seriesId == null ? null : (root, query, cb) -> cb.equal(root.get("seriesId"), seriesId);
    }

    public static Specification<Alert> withSource(com.aquasmart.alert.domain.EventSource source) {
        return source == null ? null : (root, query, cb) -> cb.equal(root.get("eventSource"), source);
    }

    public static Specification<Alert> eventAfter(Instant from) {
        return from == null ? null : (root, query, cb) -> cb.greaterThanOrEqualTo(root.get("eventAt"), from);
    }

    public static Specification<Alert> eventBefore(Instant to) {
        return to == null ? null : (root, query, cb) -> cb.lessThanOrEqualTo(root.get("eventAt"), to);
    }

    public static Specification<Alert> active() {
        return (root, query, cb) -> cb.notEqual(root.get("status"), AlertStatus.RESOLVED);
    }

    public static AlertStatus parseStatus(String value) {
        return value == null || value.isBlank() ? null : AlertStatus.valueOf(value.toUpperCase());
    }
}
