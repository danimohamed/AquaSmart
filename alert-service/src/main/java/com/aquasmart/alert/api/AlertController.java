package com.aquasmart.alert.api;

import com.aquasmart.alert.api.dto.AlertResponse;
import com.aquasmart.alert.api.dto.EvaluationRequest;
import com.aquasmart.alert.api.dto.EvaluationResult;
import com.aquasmart.alert.api.dto.NotificationResponse;
import com.aquasmart.alert.domain.EventSource;
import com.aquasmart.alert.service.AlertEvaluationService;
import com.aquasmart.alert.service.AlertQueryService;
import com.aquasmart.alert.service.EvaluationOrchestrator;
import com.aquasmart.common.api.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Alert history, acknowledgement and evaluation triggers.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Alerts", description = "Alert history, lifecycle and evaluation")
public class AlertController {

    private final AlertQueryService queries;
    private final AlertEvaluationService evaluation;
    private final EvaluationOrchestrator orchestrator;

    public AlertController(AlertQueryService queries, AlertEvaluationService evaluation,
                           EvaluationOrchestrator orchestrator) {
        this.queries = queries;
        this.evaluation = evaluation;
        this.orchestrator = orchestrator;
    }

    @GetMapping("/alerts")
    @Operation(summary = "Alert history (paginated, filterable)")
    public PageResponse<AlertResponse> list(
            @RequestParam(required = false) UUID seriesId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        return queries.list(seriesId, status, severity, source, from, to, page, size, sort);
    }

    @GetMapping("/alerts/summary")
    @Operation(summary = "Counters and latest alerts for the dashboard",
            description = "Declared before /alerts/{id}: a UUID path variable also matches the literal 'summary', and the first matching mapping would otherwise shadow this endpoint.")
    public Map<String, Object> summary() {
        return queries.summary();
    }

    @GetMapping("/alerts/{id}")
    @Operation(summary = "Alert by identifier")
    public AlertResponse get(@PathVariable UUID id) {
        return queries.get(id);
    }

    @PatchMapping("/alerts/{id}/acknowledge")
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "Acknowledge an alert on behalf of the authenticated user")
    public AlertResponse acknowledge(@PathVariable UUID id, Authentication authentication) {
        return queries.acknowledge(id, authentication == null ? null : authentication.getName());
    }

    @GetMapping("/alerts/{id}/notifications")
    @Operation(summary = "Notification attempts of an alert")
    public List<NotificationResponse> notifications(@PathVariable UUID id) {
        return queries.notifications(id);
    }

    @PostMapping("/evaluations/forecast/{predictionId}")
    @Operation(summary = "Evaluate forecast rules against a stored prediction",
            description = "Called by forecast-service right after a prediction is archived (idempotent per id).")
    public EvaluationResult evaluateForecast(@PathVariable UUID predictionId) {
        AlertEvaluationService.Outcome outcome = orchestrator.evaluatePrediction(predictionId);
        return new EvaluationResult(null, outcome.rulesEvaluated(), 0, outcome.raised(), outcome.updated(),
                outcome.suppressed());
    }

    @PostMapping("/evaluations/series/{seriesId}")
    @Operation(summary = "Evaluate measured values of a series in a range")
    public EvaluationResult evaluateSeries(
            @PathVariable UUID seriesId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        AlertEvaluationService.Outcome outcome = orchestrator.evaluateMeasurements(seriesId, from, to);
        return new EvaluationResult(seriesId, outcome.rulesEvaluated(), 0, outcome.raised(), outcome.updated(),
                outcome.suppressed());
    }

    @PostMapping("/evaluations")
    @Operation(summary = "Evaluate an explicit set of points (push contract)",
            description = "Used by its own forecast hooks and by scripts to replay a set of measured or "
                    + "predicted values against the rules of a series.")
    public EvaluationResult evaluate(@RequestBody @Valid EvaluationRequest request) {
        EventSource source = EventSource.valueOf(
                (request.source() == null ? "MEASUREMENT" : request.source()).toUpperCase());
        List<AlertEvaluationService.Point> points = request.points().stream()
                .map(p -> new AlertEvaluationService.Point(Instant.parse(p.timestamp()),
                        BigDecimal.valueOf(p.value())))
                .toList();
        AlertEvaluationService.Outcome outcome = evaluation.evaluateSeries(request.seriesId(), source,
                request.predictionId(), request.model(), request.modelVersion(), points);
        return new EvaluationResult(request.seriesId(), outcome.rulesEvaluated(), points.size(),
                outcome.raised(), outcome.updated(), outcome.suppressed());
    }

    @PostMapping("/evaluations/poll")
    @Operation(summary = "Run the polling cycle immediately (operational helper)")
    public ResponseEntity<Map<String, String>> poll() {
        orchestrator.poll();
        return ResponseEntity.accepted().body(Map.of("status", "poll triggered"));
    }
}
