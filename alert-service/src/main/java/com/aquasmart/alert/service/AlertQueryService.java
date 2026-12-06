package com.aquasmart.alert.service;

import com.aquasmart.alert.api.dto.AlertResponse;
import com.aquasmart.alert.api.dto.NotificationResponse;
import com.aquasmart.alert.client.UpstreamClients;
import com.aquasmart.alert.domain.Alert;
import com.aquasmart.alert.domain.AlertStatus;
import com.aquasmart.alert.domain.Severity;
import com.aquasmart.alert.repository.AlertRepository;
import com.aquasmart.alert.repository.AlertSpecifications;
import com.aquasmart.alert.repository.NotificationRepository;
import com.aquasmart.common.api.PageResponse;
import com.aquasmart.common.error.BusinessRuleException;
import com.aquasmart.common.error.InvalidQueryException;
import com.aquasmart.common.error.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read and lifecycle operations on alerts plus the dashboard summary.
 */
@Service
public class AlertQueryService {

    private static final Logger log = LoggerFactory.getLogger(AlertQueryService.class);

    private final AlertRepository alerts;
    private final NotificationRepository notifications;
    private final UpstreamClients upstream;
    private final AlertEvaluationService evaluation;

    public AlertQueryService(AlertRepository alerts, NotificationRepository notifications,
                             UpstreamClients upstream, AlertEvaluationService evaluation) {
        this.alerts = alerts;
        this.notifications = notifications;
        this.upstream = upstream;
        this.evaluation = evaluation;
    }

    @Transactional(readOnly = true)
    public PageResponse<AlertResponse> list(UUID seriesId, String status, String severity, String source,
                                            Instant from, Instant to, int page, int size, String sort) {
        Pageable pageable = pageable(page, size, sort);
        Specification<Alert> spec = Specification.unrestricted();
        spec = spec.and(AlertSpecifications.forSeries(seriesId));
        spec = spec.and(AlertSpecifications.withStatus(parseStatus(status)));
        spec = spec.and(AlertSpecifications.withSeverity(parseSeverity(severity)));
        spec = spec.and(AlertSpecifications.withSource(parseSource(source)));
        spec = spec.and(AlertSpecifications.eventAfter(from));
        spec = spec.and(AlertSpecifications.eventBefore(to));
        Page<Alert> result = alerts.findAll(spec, pageable);
        return PageResponse.from(result, this::toResponse);
    }

    @Transactional(readOnly = true)
    public AlertResponse get(UUID id) {
        return toResponse(require(id));
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> notifications(UUID alertId) {
        require(alertId);
        return notifications.findByAlertIdOrderByCreatedAtDesc(alertId).stream()
                .map(n -> new NotificationResponse(n.getId(), n.getChannel().name(), n.getRecipient(),
                        n.getStatus().name(), n.getDetail(), n.getCreatedAt()))
                .toList();
    }

    /**
     * Acknowledge an alert. Acknowledging twice is idempotent; a resolved alert
     * cannot be acknowledged.
     */
    @Transactional
    public AlertResponse acknowledge(UUID id, String user) {
        Alert alert = require(id);
        if (alert.getStatus() == AlertStatus.RESOLVED) {
            throw new BusinessRuleException("ALERT_RESOLVED",
                    "Alert " + id + " is already resolved and cannot be acknowledged",
                    Map.of("status", alert.getStatus().name()));
        }
        if (alert.getStatus() == AlertStatus.ACKNOWLEDGED) {
            return toResponse(alert);
        }
        alert.acknowledge(user == null || user.isBlank() ? "unknown" : user, Instant.now());
        alerts.save(alert);
        log.info("Alert {} acknowledged by {}", id, alert.getAcknowledgedBy());
        return toResponse(alert);
    }

    /**
     * Aggregate counters and recent alerts for the dashboard. Nothing here is
     * fabricated: counts come from the database and the latest alerts from rows.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> summary() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("active", alerts.countByStatus(AlertStatus.ACTIVE));
        out.put("acknowledged", alerts.countByStatus(AlertStatus.ACKNOWLEDGED));
        out.put("resolved", alerts.countByStatus(AlertStatus.RESOLVED));
        out.put("criticalActive", alerts.countByStatusAndSeverity(AlertStatus.ACTIVE, Severity.CRITICAL));
        out.put("warningActive", alerts.countByStatusAndSeverity(AlertStatus.ACTIVE, Severity.WARNING));
        out.put("latest", alerts.findTop20ByOrderByCreatedAtDesc().stream().map(this::toResponse).toList());
        out.put("lastAlertAt", alerts.lastAlertAt());
        return out;
    }

    private Alert require(UUID id) {
        return alerts.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Alert " + id + " does not exist"));
    }

    private static AlertStatus parseStatus(String status) {
        try {
            return AlertSpecifications.parseStatus(status);
        } catch (IllegalArgumentException ex) {
            throw new InvalidQueryException("status must be ACTIVE, ACKNOWLEDGED or RESOLVED");
        }
    }

    private static Severity parseSeverity(String severity) {
        if (severity == null || severity.isBlank()) {
            return null;
        }
        try {
            return Severity.valueOf(severity.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new InvalidQueryException("severity must be INFO, WARNING or CRITICAL");
        }
    }

    private static com.aquasmart.alert.domain.EventSource parseSource(String source) {
        if (source == null || source.isBlank()) {
            return null;
        }
        try {
            return com.aquasmart.alert.domain.EventSource.valueOf(source.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new InvalidQueryException("source must be MEASUREMENT or FORECAST");
        }
    }

    static Pageable pageable(int page, int size, String sort) {
        if (page < 0 || size < 1 || size > com.aquasmart.common.api.PaginationLimits.MAX_PAGE_SIZE) {
            throw new InvalidQueryException("page must be >= 0 and size between 1 and "
                    + com.aquasmart.common.api.PaginationLimits.MAX_PAGE_SIZE);
        }
        String[] parts = sort == null || sort.isBlank() ? new String[]{"eventAt", "desc"} : sort.split(",");
        String property = parts[0].trim();
        boolean descending = parts.length < 2 || "desc".equalsIgnoreCase(parts[1].trim());
        String field = switch (property) {
            case "eventAt", "createdAt", "observedValue", "severity", "status" -> property;
            default -> "eventAt";
        };
        return PageRequest.of(page, size, Sort.by(descending ? Sort.Direction.DESC : Sort.Direction.ASC, field));
    }

    public AlertResponse toResponse(Alert alert) {
        return new AlertResponse(alert.getId(), alert.getRule().getId(), alert.getSeriesId(),
                alert.getRule().getSeriesLabel(), alert.getRule().getDatasetKind().name(),
                alert.getPredictionId(), alert.getSeverity().name(), alert.getStatus().name(),
                alert.getMetric().name(), alert.getEventSource().name(), alert.getDirection().name(),
                alert.getThresholdValue(), alert.getObservedValue(), alert.getUnit(), alert.getEventAt(),
                alert.getModel(), alert.getModelVersion(), alert.getMessage(), alert.getFirstOccurredAt(),
                alert.getOccurrences(), alert.getAcknowledgedAt(), alert.getAcknowledgedBy(),
                alert.getResolvedAt(), alert.getCreatedAt());
    }
}
