package com.aquasmart.alert.domain;

import com.aquasmart.common.api.DatasetKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A threshold rule for one series and one metric.
 *
 * <p>Upper and lower thresholds are independent; each has a warning and a
 * critical level. A value strictly above {@code upper_warning} (or below
 * {@code lower_warning}) raises the rule's configured severity; a value beyond
 * the critical level always raises CRITICAL. The {@code sustainedPoints} option
 * requires a run of consecutive points before an alert is raised, which turns
 * a noisy time series into stable alerts.</p>
 */
@Entity
@Table(name = "alert_rules",
        indexes = {
                @Index(name = "idx_alert_rules_series", columnList = "series_id"),
                @Index(name = "idx_alert_rules_kind", columnList = "dataset_kind")
        })
public class AlertRule {

    @Id
    @UuidGenerator
    private UUID id;

    @Column(name = "series_id", nullable = false)
    private UUID seriesId;

    @Column(name = "series_label", length = 200)
    private String seriesLabel;

    @Enumerated(EnumType.STRING)
    @Column(name = "dataset_kind", nullable = false, length = 40)
    private DatasetKind datasetKind;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Metric metric;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_source", nullable = false, length = 20)
    private EventSource eventSource;

    @Column(name = "upper_warning", precision = 18, scale = 6)
    private BigDecimal upperWarning;

    @Column(name = "upper_critical", precision = 18, scale = 6)
    private BigDecimal upperCritical;

    @Column(name = "lower_warning", precision = 18, scale = 6)
    private BigDecimal lowerWarning;

    @Column(name = "lower_critical", precision = 18, scale = 6)
    private BigDecimal lowerCritical;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Severity severity;

    @Column(name = "sustained_points", nullable = false)
    private int sustainedPoints = 1;

    @Column(nullable = false, length = 40)
    private String unit;

    @Column(name = "evaluation_interval_minutes")
    private Integer evaluationIntervalMinutes;

    @Column(name = "notify_webhook", length = 500)
    private String notifyWebhook;

    @Column(name = "notify_email", length = 200)
    private String notifyEmail;

    @Column(name = "notify_console", nullable = false)
    private boolean notifyConsole = true;

    @Column(nullable = false)
    private boolean enabled = true;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AlertRule() {
    }

    public AlertRule(UUID seriesId, String seriesLabel, DatasetKind datasetKind, Metric metric,
                     EventSource eventSource, String unit, Severity severity) {
        this.seriesId = seriesId;
        this.seriesLabel = seriesLabel;
        this.datasetKind = datasetKind;
        this.metric = metric;
        this.eventSource = eventSource;
        this.unit = unit;
        this.severity = severity;
    }

    /**
     * Replace the threshold configuration (nulls clear a bound).
     */
    public void configure(BigDecimal upperWarning, BigDecimal upperCritical, BigDecimal lowerWarning,
                          BigDecimal lowerCritical, Severity severity, int sustainedPoints, String unit,
                          Integer evaluationIntervalMinutes, boolean notifyConsole, String notifyWebhook,
                          String notifyEmail, boolean enabled, String seriesLabel) {
        this.upperWarning = upperWarning;
        this.upperCritical = upperCritical;
        this.lowerWarning = lowerWarning;
        this.lowerCritical = lowerCritical;
        this.severity = severity;
        this.sustainedPoints = sustainedPoints;
        this.unit = unit;
        this.evaluationIntervalMinutes = evaluationIntervalMinutes;
        this.notifyConsole = notifyConsole;
        this.notifyWebhook = notifyWebhook;
        this.notifyEmail = notifyEmail;
        this.enabled = enabled;
        if (seriesLabel != null) {
            this.seriesLabel = seriesLabel;
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getSeriesId() {
        return seriesId;
    }

    public String getSeriesLabel() {
        return seriesLabel;
    }

    public DatasetKind getDatasetKind() {
        return datasetKind;
    }

    public Metric getMetric() {
        return metric;
    }

    public EventSource getEventSource() {
        return eventSource;
    }

    public BigDecimal getUpperWarning() {
        return upperWarning;
    }

    public BigDecimal getUpperCritical() {
        return upperCritical;
    }

    public BigDecimal getLowerWarning() {
        return lowerWarning;
    }

    public BigDecimal getLowerCritical() {
        return lowerCritical;
    }

    public Severity getSeverity() {
        return severity;
    }

    public int getSustainedPoints() {
        return sustainedPoints;
    }

    public String getUnit() {
        return unit;
    }

    public Integer getEvaluationIntervalMinutes() {
        return evaluationIntervalMinutes;
    }

    public String getNotifyWebhook() {
        return notifyWebhook;
    }

    public String getNotifyEmail() {
        return notifyEmail;
    }

    public boolean isNotifyConsole() {
        return notifyConsole;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
