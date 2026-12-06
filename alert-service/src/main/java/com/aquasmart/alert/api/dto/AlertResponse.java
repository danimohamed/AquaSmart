package com.aquasmart.alert.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Read model of an alert. {@code eventSource} tells whether the threshold was
 * crossed by a measured value or by a forecast, and {@code direction} on which
 * side.
 */
public record AlertResponse(
        UUID id,
        UUID ruleId,
        UUID seriesId,
        String seriesLabel,
        String datasetKind,
        UUID predictionId,
        String severity,
        String status,
        String metric,
        String eventSource,
        String direction,
        BigDecimal thresholdValue,
        BigDecimal observedValue,
        String unit,
        Instant eventAt,
        String model,
        String modelVersion,
        String message,
        Instant firstOccurredAt,
        int occurrences,
        Instant acknowledgedAt,
        String acknowledgedBy,
        Instant resolvedAt,
        Instant createdAt) {
}
