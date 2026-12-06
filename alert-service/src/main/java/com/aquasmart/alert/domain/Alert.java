package com.aquasmart.alert.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * An alert raised by a rule.
 *
 * <p>{@code dedupKey} identifies the real-world event: series + metric +
 * direction + the period bucket the violation belongs to. A repeated evaluation
 * of the same event updates the existing row (strike count, last value,
 * severity) instead of creating a duplicate. See {@link DedupPolicy}.</p>
 */
@Entity
@Table(name = "alerts",
        indexes = {
                @Index(name = "idx_alerts_series_event", columnList = "series_id,event_at"),
                @Index(name = "idx_alerts_status_severity", columnList = "status,severity"),
                @Index(name = "idx_alerts_created", columnList = "created_at")
        })
public class Alert {

    @Id
    @UuidGenerator
    private UUID id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "rule_id", nullable = false)
    private AlertRule rule;

    @Column(name = "series_id", nullable = false)
    private UUID seriesId;

    @Column(name = "prediction_id")
    private UUID predictionId;

    @Column(name = "dedup_key", nullable = false, length = 200, unique = true)
    private String dedupKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Severity severity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AlertStatus status = AlertStatus.ACTIVE;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Metric metric;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_source", nullable = false, length = 20)
    private EventSource eventSource;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Direction direction;

    @Column(name = "threshold_value", nullable = false, precision = 18, scale = 6)
    private BigDecimal thresholdValue;

    @Column(name = "observed_value", nullable = false, precision = 18, scale = 6)
    private BigDecimal observedValue;

    @Column(nullable = false, length = 40)
    private String unit;

    @Column(name = "event_at", nullable = false)
    private Instant eventAt;

    @Column(length = 20)
    private String model;

    @Column(name = "model_version", length = 40)
    private String modelVersion;

    @Column(length = 500)
    private String message;

    @Column(name = "first_occurred_at", nullable = false)
    private Instant firstOccurredAt;

    @Column(nullable = false)
    private int occurrences = 1;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Column(name = "acknowledged_by", length = 80)
    private String acknowledgedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Alert() {
    }

    public Alert(AlertRule rule, String dedupKey, Severity severity, Metric metric, EventSource eventSource,
                 Direction direction, BigDecimal thresholdValue, BigDecimal observedValue, String unit,
                 Instant eventAt, UUID predictionId, String model, String modelVersion, String message) {
        this.rule = rule;
        this.seriesId = rule.getSeriesId();
        this.dedupKey = dedupKey;
        this.severity = severity;
        this.metric = metric;
        this.eventSource = eventSource;
        this.direction = direction;
        this.thresholdValue = thresholdValue;
        this.observedValue = observedValue;
        this.unit = unit;
        this.eventAt = eventAt;
        this.predictionId = predictionId;
        this.model = model;
        this.modelVersion = modelVersion;
        this.message = message;
        this.firstOccurredAt = eventAt;
    }

    /**
     * A repeated evaluation of the same event: keep one row, refresh its state.
     */
    public void observeAgain(BigDecimal observedValue, Instant eventAt, Severity severity) {
        this.occurrences++;
        this.observedValue = observedValue;
        this.eventAt = eventAt;
        if (severity.atLeast(this.severity)) {
            this.severity = severity;
        }
        if (this.status == AlertStatus.ACTIVE) {
            this.acknowledgedAt = null;
            this.acknowledgedBy = null;
        }
    }

    public void acknowledge(String user, Instant at) {
        this.status = AlertStatus.ACKNOWLEDGED;
        this.acknowledgedBy = user;
        this.acknowledgedAt = at;
    }

    public void reopen() {
        this.status = AlertStatus.ACTIVE;
        this.acknowledgedAt = null;
        this.acknowledgedBy = null;
    }

    public void resolve(Instant at) {
        this.status = AlertStatus.RESOLVED;
        this.resolvedAt = at;
    }

    public UUID getId() {
        return id;
    }

    public AlertRule getRule() {
        return rule;
    }

    public UUID getSeriesId() {
        return seriesId;
    }

    public UUID getPredictionId() {
        return predictionId;
    }

    public String getDedupKey() {
        return dedupKey;
    }

    public Severity getSeverity() {
        return severity;
    }

    public AlertStatus getStatus() {
        return status;
    }

    public Metric getMetric() {
        return metric;
    }

    public EventSource getEventSource() {
        return eventSource;
    }

    public Direction getDirection() {
        return direction;
    }

    public BigDecimal getThresholdValue() {
        return thresholdValue;
    }

    public BigDecimal getObservedValue() {
        return observedValue;
    }

    public String getUnit() {
        return unit;
    }

    public Instant getEventAt() {
        return eventAt;
    }

    public String getModel() {
        return model;
    }

    public String getModelVersion() {
        return modelVersion;
    }

    public String getMessage() {
        return message;
    }

    public Instant getFirstOccurredAt() {
        return firstOccurredAt;
    }

    public int getOccurrences() {
        return occurrences;
    }

    public Instant getAcknowledgedAt() {
        return acknowledgedAt;
    }

    public String getAcknowledgedBy() {
        return acknowledgedBy;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
