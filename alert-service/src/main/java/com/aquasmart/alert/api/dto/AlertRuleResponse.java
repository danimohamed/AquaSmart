package com.aquasmart.alert.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Read model of a threshold rule.
 */
public record AlertRuleResponse(
        UUID id,
        UUID seriesId,
        String seriesLabel,
        String datasetKind,
        String metric,
        String eventSource,
        BigDecimal upperWarning,
        BigDecimal upperCritical,
        BigDecimal lowerWarning,
        BigDecimal lowerCritical,
        String severity,
        int sustainedPoints,
        String unit,
        Integer evaluationIntervalMinutes,
        boolean notifyConsole,
        String notifyWebhook,
        String notifyEmail,
        boolean enabled,
        Instant createdAt,
        Instant updatedAt) {
}
