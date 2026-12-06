package com.aquasmart.alert.api.dto;

import com.aquasmart.alert.domain.Metric;
import com.aquasmart.alert.domain.Severity;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Create or update a threshold rule.
 *
 * <p>At least one of the four bounds is required. Bounds must be ordered:
 * {@code lowerCritical < lowerWarning < upperWarning < upperCritical} whenever
 * both sides of a pair are present. Notification preferences are per channel
 * and never contain credentials (the webhook URL is an operational setting, not
 * a secret committed to source control).</p>
 */
public record AlertRuleRequest(
        @NotNull UUID seriesId,
        String seriesLabel,
        @NotBlank String datasetKind,
        @NotNull String metric,
        String eventSource,
        BigDecimal upperWarning,
        BigDecimal upperCritical,
        BigDecimal lowerWarning,
        BigDecimal lowerCritical,
        String severity,
        Integer sustainedPoints,
        @NotBlank String unit,
        Integer evaluationIntervalMinutes,
        Boolean notifyConsole,
        String notifyWebhook,
        String notifyEmail,
        Boolean enabled) {

    @AssertTrue(message = "at least one threshold (upper or lower, warning or critical) is required")
    public boolean isThresholdPresent() {
        return upperWarning != null || upperCritical != null || lowerWarning != null || lowerCritical != null;
    }

    @AssertTrue(message = "upperWarning must be strictly below upperCritical")
    public boolean isUpperOrdered() {
        return upperWarning == null || upperCritical == null || upperWarning.compareTo(upperCritical) < 0;
    }

    @AssertTrue(message = "lowerCritical must be strictly below lowerWarning")
    public boolean isLowerOrdered() {
        return lowerWarning == null || lowerCritical == null || lowerCritical.compareTo(lowerWarning) < 0;
    }

    @AssertTrue(message = "sustainedPoints must be between 1 and 100")
    public boolean isSustainedReasonable() {
        return sustainedPoints == null || (sustainedPoints >= 1 && sustainedPoints <= 100);
    }

    @AssertTrue(message = "notifyWebhook must be an http(s) URL")
    public boolean isWebhookValid() {
        return notifyWebhook == null || notifyWebhook.isBlank()
                || notifyWebhook.startsWith("http://") || notifyWebhook.startsWith("https://");
    }

    public Metric metricEnum() {
        return Metric.valueOf(metric.toUpperCase());
    }

    public Severity severityEnum() {
        return severity == null ? Severity.WARNING : Severity.valueOf(severity.toUpperCase());
    }
}
