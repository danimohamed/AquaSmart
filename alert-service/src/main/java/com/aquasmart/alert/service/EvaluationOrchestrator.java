package com.aquasmart.alert.service;

import com.aquasmart.alert.client.UpstreamClients;
import com.aquasmart.alert.domain.EventSource;
import com.aquasmart.alert.repository.AlertRuleRepository;
import com.aquasmart.common.error.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Orchestrates evaluation against the source data:
 *
 * <ul>
 *   <li>{@link #evaluatePrediction(UUID)} — the forecast-service calls this
 *       after storing a prediction (push);</li>
 *   <li>{@link #poll()} — a scheduled safety net that evaluates predictions
 *       stored during the last window in case a push was lost, and re-evaluates
 *       measured values for measurement rules.</li>
 * </ul>
 *
 * <p>Prediction evaluation downgrades unresolvable references (a prediction
 * whose series is unknown to measurement-service) to a no-op with a warning;</p>
 */
@Service
public class EvaluationOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(EvaluationOrchestrator.class);

    private final UpstreamClients upstream;
    private final AlertRuleRepository rules;
    private final AlertEvaluationService evaluation;

    /** Predictions already evaluated in this process (bounded de-duplication). */
    private final java.util.Set<UUID> evaluated =
            java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());

    private final long pollWindowMinutes;

    public EvaluationOrchestrator(UpstreamClients upstream, AlertRuleRepository rules,
                                  AlertEvaluationService evaluation,
                                  @org.springframework.beans.factory.annotation.Value(
                                          "${aquasmart.alerts.poll-window-minutes:30}") long pollWindowMinutes) {
        this.upstream = upstream;
        this.rules = rules;
        this.evaluation = evaluation;
        this.pollWindowMinutes = pollWindowMinutes;
    }

    /**
     * Evaluate every forecast-based rule against a stored prediction.
     */
    public AlertEvaluationService.Outcome evaluatePrediction(UUID predictionId) {
        if (!evaluated.add(predictionId)) {
            return AlertEvaluationService.Outcome.empty();
        }
        UpstreamClients.PredictionDto prediction = upstream.prediction(predictionId);
        if (prediction == null || !"COMPLETED".equalsIgnoreCase(prediction.status())) {
            return AlertEvaluationService.Outcome.empty();
        }
        UUID seriesId = UUID.fromString(prediction.seriesId());
        List<AlertEvaluationService.Point> points = new ArrayList<>();
        for (UpstreamClients.PredictionValueDto value : prediction.values()) {
            points.add(new AlertEvaluationService.Point(parseInstant(value.forecastAt()), value.predicted()));
        }
        return evaluation.evaluate(new AlertEvaluationService.EvaluationContext(seriesId,
                EventSource.FORECAST, predictionId, prediction.model(), prediction.modelVersion()), points);
    }

    /**
     * Evaluate the measured values of a series, read from measurement-service.
     */
    public AlertEvaluationService.Outcome evaluateMeasurements(UUID seriesId, Instant from, Instant to) {
        UpstreamClients.SeriesDto series;
        try {
            series = upstream.series(seriesId);
        } catch (ResourceNotFoundException ex) {
            log.warn("Measurement evaluation skipped: series {} is unknown to measurement-service", seriesId);
            return AlertEvaluationService.Outcome.empty();
        }
        if (series == null) {
            return AlertEvaluationService.Outcome.empty();
        }
        List<UpstreamClients.PointDto> points = upstream.measuredPoints(seriesId, from, to);
        List<AlertEvaluationService.Point> mapped = points.stream()
                .map(p -> new AlertEvaluationService.Point(parseInstant(p.observedAt()),
                        BigDecimal.valueOf(p.value())))
                .toList();
        return evaluation.evaluate(new AlertEvaluationService.EvaluationContext(seriesId,
                EventSource.MEASUREMENT, null, null, null), mapped);
    }

    /**
     * Scheduled safety net: predictions stored in the recent window, plus the
     * measured values of recent points for measurement rules.
     */
    @Scheduled(fixedDelayString = "${aquasmart.alerts.poll-interval-ms:60000}",
            initialDelayString = "${aquasmart.alerts.poll-interval-ms:60000}")
    public void poll() {
        if (!upstream.measurementConfigured()) {
            return;
        }
        try {
            Instant since = Instant.now().minusSeconds(pollWindowMinutes * 60);
            List<UpstreamClients.PredictionDto> recent = upstream.predictionsSince(since);
            for (UpstreamClients.PredictionDto prediction : recent) {
                try {
                    evaluatePrediction(UUID.fromString(prediction.id()));
                } catch (RuntimeException ex) {
                    log.warn("Scheduled evaluation of prediction {} failed: {}", prediction.id(), ex.getMessage());
                }
            }
            for (var rule : rules.findByEnabledTrue()) {
                if (rule.getMetric() != com.aquasmart.alert.domain.Metric.MEASUREMENT) {
                    continue;
                }
                try {
                    evaluateMeasurements(rule.getSeriesId(), since, Instant.now());
                } catch (RuntimeException ex) {
                    log.warn("Scheduled measurement evaluation of series {} failed: {}",
                            rule.getSeriesId(), ex.getMessage());
                }
            }
        } catch (RuntimeException ex) {
            log.warn("Alert polling cycle skipped: {}", ex.getMessage());
        }
    }

    private static Instant parseInstant(String value) {
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ex) {
            return java.time.OffsetDateTime.parse(value).toInstant();
        }
    }
}
