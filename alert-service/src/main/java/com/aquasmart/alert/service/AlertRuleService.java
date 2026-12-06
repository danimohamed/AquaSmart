package com.aquasmart.alert.service;

import com.aquasmart.alert.api.dto.AlertRuleRequest;
import com.aquasmart.alert.api.dto.AlertRuleResponse;
import com.aquasmart.alert.domain.AlertRule;
import com.aquasmart.alert.domain.EventSource;
import com.aquasmart.alert.domain.Metric;
import com.aquasmart.alert.domain.Severity;
import com.aquasmart.alert.repository.AlertRuleRepository;
import com.aquasmart.common.api.DatasetKind;
import com.aquasmart.common.error.BusinessRuleException;
import com.aquasmart.common.error.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * CRUD of threshold rules, including the guard that a series cannot have two
 * rules for the same metric/source pair (two competing thresholds would make
 * the alert semantics ambiguous).
 */
@Service
public class AlertRuleService {

    private final AlertRuleRepository rules;

    public AlertRuleService(AlertRuleRepository rules) {
        this.rules = rules;
    }

    @Transactional
    public AlertRuleResponse create(AlertRuleRequest request) {
        Metric metric = request.metricEnum();
        EventSource source = parseSource(request.eventSource(), metric);
        DatasetKind kind = DatasetKind.fromSlug(request.datasetKind());
        if (rules.existsBySeriesIdAndMetricAndEventSource(request.seriesId(), metric, source)) {
            throw new BusinessRuleException("RULE_ALREADY_EXISTS",
                    "Series " + request.seriesId() + " already has a " + metric + " rule for " + source
                            + "; update it instead of creating a second one",
                    java.util.Map.of("seriesId", request.seriesId().toString(),
                            "metric", metric.name(), "eventSource", source.name()));
        }
        AlertRule rule = new AlertRule(request.seriesId(), request.seriesLabel(), kind, metric, source,
                request.unit().trim(), request.severityEnum());
        apply(rule, request);
        return toResponse(rules.save(rule));
    }

    @Transactional
    public AlertRuleResponse update(UUID id, AlertRuleRequest request) {
        AlertRule rule = require(id);
        Metric metric = request.metricEnum();
        EventSource source = parseSource(request.eventSource(), metric);
        if (rule.getMetric() != metric || rule.getEventSource() != source) {
            throw new BusinessRuleException("RULE_TYPE_IMMUTABLE",
                    "The metric and source of an existing rule cannot change; create a new rule instead",
                    java.util.Map.of("metric", rule.getMetric().name(), "eventSource", rule.getEventSource().name()));
        }
        apply(rule, request);
        return toResponse(rules.save(rule));
    }

    @Transactional
    public AlertRuleResponse setEnabled(UUID id, boolean enabled) {
        AlertRule rule = require(id);
        AlertRuleRequest current = new AlertRuleRequest(rule.getSeriesId(), rule.getSeriesLabel(),
                rule.getDatasetKind().name(), rule.getMetric().name(), rule.getEventSource().name(),
                rule.getUpperWarning(), rule.getUpperCritical(), rule.getLowerWarning(), rule.getLowerCritical(),
                rule.getSeverity().name(), rule.getSustainedPoints(), rule.getUnit(),
                rule.getEvaluationIntervalMinutes(), rule.isNotifyConsole(), rule.getNotifyWebhook(),
                rule.getNotifyEmail(), enabled);
        return update(id, current);
    }

    @Transactional(readOnly = true)
    public List<AlertRuleResponse> list(String datasetKind) {
        List<AlertRule> all = rules.findAllByOrderByCreatedAtDesc();
        if (datasetKind == null || datasetKind.isBlank()) {
            return all.stream().map(this::toResponse).toList();
        }
        DatasetKind kind = DatasetKind.fromSlug(datasetKind);
        return all.stream().filter(r -> r.getDatasetKind() == kind).map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public AlertRuleResponse get(UUID id) {
        return toResponse(require(id));
    }

    @Transactional(readOnly = true)
    public AlertRule require(UUID id) {
        return rules.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Alert rule " + id + " does not exist"));
    }

    private void apply(AlertRule rule, AlertRuleRequest request) {
        int sustained = request.sustainedPoints() == null ? 1 : request.sustainedPoints();
        String unit = request.unit().trim();
        Severity severity = request.severityEnum();
        BigDecimal upperWarning = request.upperWarning();
        BigDecimal upperCritical = request.upperCritical();
        BigDecimal lowerWarning = request.lowerWarning();
        BigDecimal lowerCritical = request.lowerCritical();
        validateBounds(upperWarning, upperCritical, lowerWarning, lowerCritical);
        rule.configure(upperWarning, upperCritical, lowerWarning, lowerCritical, severity, sustained, unit,
                request.evaluationIntervalMinutes(), request.notifyConsole() == null || request.notifyConsole(),
                blankToNull(request.notifyWebhook()), blankToNull(request.notifyEmail()),
                request.enabled() == null || request.enabled(), request.seriesLabel());
    }

    /**
     * A "warning" bound without the matching critical bound is legal (a single
     * level rule); the ordering is enforced by the request assertions, and
     * re-checked here so that direct service calls stay safe too.
     */
    static void validateBounds(BigDecimal upperWarning, BigDecimal upperCritical, BigDecimal lowerWarning,
                               BigDecimal lowerCritical) {
        if (upperWarning != null && upperCritical != null && upperWarning.compareTo(upperCritical) >= 0) {
            throw new BusinessRuleException("INVALID_THRESHOLDS",
                    "upperWarning must be strictly below upperCritical",
                    java.util.Map.of("upperWarning", upperWarning, "upperCritical", upperCritical));
        }
        if (lowerWarning != null && lowerCritical != null && lowerCritical.compareTo(lowerWarning) >= 0) {
            throw new BusinessRuleException("INVALID_THRESHOLDS",
                    "lowerCritical must be strictly below lowerWarning",
                    java.util.Map.of("lowerWarning", lowerWarning, "lowerCritical", lowerCritical));
        }
        if (upperWarning == null && upperCritical == null && lowerWarning == null && lowerCritical == null) {
            throw new BusinessRuleException("INVALID_THRESHOLDS",
                    "At least one threshold is required", java.util.Map.of());
        }
    }

    static EventSource parseSource(String value, Metric metric) {
        if (value == null || value.isBlank()) {
            return metric == Metric.FORECAST ? EventSource.FORECAST : EventSource.MEASUREMENT;
        }
        return EventSource.valueOf(value.trim().toUpperCase());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public AlertRuleResponse toResponse(AlertRule rule) {
        return new AlertRuleResponse(rule.getId(), rule.getSeriesId(), rule.getSeriesLabel(),
                rule.getDatasetKind().name(), rule.getMetric().name(), rule.getEventSource().name(),
                rule.getUpperWarning(), rule.getUpperCritical(), rule.getLowerWarning(), rule.getLowerCritical(),
                rule.getSeverity().name(), rule.getSustainedPoints(), rule.getUnit(),
                rule.getEvaluationIntervalMinutes(), rule.isNotifyConsole(), rule.getNotifyWebhook(),
                rule.getNotifyEmail(), rule.isEnabled(), rule.getCreatedAt(), rule.getUpdatedAt());
    }
}
