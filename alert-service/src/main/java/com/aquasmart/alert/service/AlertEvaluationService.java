package com.aquasmart.alert.service;

import com.aquasmart.alert.domain.Alert;
import com.aquasmart.alert.domain.AlertRule;
import com.aquasmart.alert.domain.AlertStatus;
import com.aquasmart.alert.domain.DedupPolicy;
import com.aquasmart.alert.domain.Direction;
import com.aquasmart.alert.domain.EventSource;
import com.aquasmart.alert.domain.Metric;
import com.aquasmart.alert.domain.Severity;
import com.aquasmart.alert.repository.AlertRepository;
import com.aquasmart.alert.repository.AlertRuleRepository;
import com.aquasmart.alert.service.ThresholdEvaluator.Violation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Compares a time-ordered list of points against the enabled rules of a series
 * and maintains the alert lifecycle: raise, update (deduplication), re-open and
 * resolve.
 */
@Service
public class AlertEvaluationService {

    private static final Logger log = LoggerFactory.getLogger(AlertEvaluationService.class);

    /**
     * A point to evaluate.
     */
    public record Point(Instant timestamp, BigDecimal value) {
    }

    /**
     * Context of one evaluation batch.
     */
    public record EvaluationContext(UUID seriesId, EventSource source, UUID predictionId, String model,
                                    String modelVersion) {
    }

    /**
     * Outcome of one evaluation.
     */
    public record Outcome(List<UUID> raised, List<UUID> updated, List<UUID> suppressed, int rulesEvaluated) {

        public static Outcome empty() {
            return new Outcome(List.of(), List.of(), List.of(), 0);
        }
    }

    private final AlertRuleRepository rules;
    private final AlertRepository alerts;
    private final NotificationService notifications;

    @Value("${aquasmart.alerts.dedup-suppress-hours:12}")
    private long suppressAfterAckHours;

    public AlertEvaluationService(AlertRuleRepository rules, AlertRepository alerts,
                                  NotificationService notifications) {
        this.rules = rules;
        this.alerts = alerts;
        this.notifications = notifications;
    }

    /**
     * Evaluate one series' points against every enabled rule that watches the
     * matching metric/source.
     */
    @Transactional
    public Outcome evaluate(EvaluationContext context, List<Point> points) {
        if (points == null || points.isEmpty()) {
            return Outcome.empty();
        }
        List<Point> ordered = new ArrayList<>(points);
        ordered.sort(java.util.Comparator.comparing(Point::timestamp));
        List<UUID> raised = new ArrayList<>();
        List<UUID> updated = new ArrayList<>();
        List<UUID> suppressed = new ArrayList<>();
        int evaluated = 0;
        for (AlertRule rule : rules.findBySeriesId(context.seriesId())) {
            if (!rule.isEnabled()) {
                continue;
            }
            EventSource expected = rule.getMetric() == Metric.FORECAST ? EventSource.FORECAST
                    : EventSource.MEASUREMENT;
            if (rule.getEventSource() != expected || context.source() != expected) {
                continue;
            }
            evaluated++;
            List<BigDecimal> values = ordered.stream().map(Point::value).toList();
            List<Violation> violations = ThresholdEvaluator.evaluate(rule, values);
            apply(rule, context, ordered, violations, raised, updated, suppressed);
            resolveClearedViolations(rule, context, ordered, violations);
        }
        return new Outcome(List.copyOf(raised), List.copyOf(updated), List.copyOf(suppressed), evaluated);
    }

    private void apply(AlertRule rule, EvaluationContext context, List<Point> ordered,
                       List<Violation> violations, List<UUID> raised, List<UUID> updated,
                       List<UUID> suppressed) {
        Set<Direction> activeDirections = new LinkedHashSet<>();
        for (Violation violation : violations) {
            Point point = ordered.get(violation.index());
            activeDirections.add(violation.direction());
            String key = DedupPolicy.dedupKey(rule, context.seriesId(), violation.direction(), point.timestamp());
            Optional<Alert> existing = alerts.findByDedupKey(key);
            if (existing.isPresent()) {
                Alert alert = existing.get();
                if (suppressedAfterAck(alert, point.timestamp())) {
                    suppressed.add(alert.getId());
                    continue;
                }
                alert.observeAgain(violation.value(), point.timestamp(), violation.severity());
                if (alert.getStatus() == AlertStatus.RESOLVED) {
                    alert.reopen();
                }
                alerts.save(alert);
                updated.add(alert.getId());
                continue;
            }
            // No alert for this bucket: raise the event (a critical hit during
            // the same period upgrades the existing alert instead).
            Alert alert = alerts.save(new Alert(rule, key, violation.severity(), rule.getMetric(),
                    context.source(), violation.direction(), violation.boundary(), violation.value(),
                    rule.getUnit(), point.timestamp(), context.predictionId(), context.model(),
                    context.modelVersion(), message(rule, context, violation)));
            raised.add(alert.getId());
            notifications.notify(alert);
            log.info("Alert {} raised: {} {} {} {} on series {}", alert.getId(), alert.getSeverity(),
                    violation.direction(), violation.value() + " " + rule.getUnit(), context.source(),
                    context.seriesId());
        }
    }

    /**
     * Measured violations that are no longer present are resolved. Forecast
     * alerts are point-in-time warnings and are left for acknowledgement.
     */
    private void resolveClearedViolations(AlertRule rule, EvaluationContext context, List<Point> ordered,
                                          List<Violation> violations) {
        if (context.source() != EventSource.MEASUREMENT) {
            return;
        }
        Set<Direction> stillViolating = new LinkedHashSet<>();
        violations.forEach(v -> stillViolating.add(v.direction()));
        Instant evaluatedAt = ordered.get(ordered.size() - 1).timestamp();
        for (Alert alert : alerts.findOpenForRuleAndDirection(rule.getId(), Direction.ABOVE)) {
            if (!stillViolating.contains(alert.getDirection())) {
                alert.resolve(evaluatedAt);
                alerts.save(alert);
            }
        }
        for (Alert alert : alerts.findOpenForRuleAndDirection(rule.getId(), Direction.BELOW)) {
            if (!stillViolating.contains(alert.getDirection())) {
                alert.resolve(evaluatedAt);
                alerts.save(alert);
            }
        }
    }

    private boolean suppressedAfterAck(Alert alert, Instant eventAt) {
        if (suppressAfterAckHours <= 0 || alert.getStatus() != AlertStatus.ACKNOWLEDGED
                || alert.getAcknowledgedAt() == null) {
            return false;
        }
        Instant until = alert.getAcknowledgedAt().plusSeconds(suppressAfterAckHours * 3600);
        return eventAt.isBefore(until);
    }

    private static String message(AlertRule rule, EvaluationContext context, Violation violation) {
        String subject = context.source() == EventSource.FORECAST
                ? "Predicted value " + violation.value() + " " + rule.getUnit() + " (model "
                + (context.model() == null ? "?" : context.model()) + ")"
                : "Measured value " + violation.value() + " " + rule.getUnit();
        String bound = violation.direction() == Direction.ABOVE ? "above" : "below";
        return subject + " is " + bound + " the " + violation.severity().name().toLowerCase()
                + " threshold " + violation.boundary() + " " + rule.getUnit();
    }

    /**
     * Re-evaluate the measured history of every enabled measurement rule on the
     * series in the last {@code windowMinutes} (used by the scheduler).
     */
    @Transactional
    public Outcome evaluateSeries(UUID seriesId, EventSource source, UUID predictionId, String model,
                                  String modelVersion, List<Point> points) {
        return evaluate(new EvaluationContext(seriesId, source, predictionId, model, modelVersion), points);
    }

    /**
     * Severity of the most severe open alert of a series (dashboard summary).
     */
    @Transactional(readOnly = true)
    public Optional<Severity> worstOpenSeverity(UUID seriesId) {
        return alerts.findOpenMeasured(seriesId).stream().map(Alert::getSeverity)
                .max(java.util.Comparator.naturalOrder());
    }
}
