package com.aquasmart.measurement.api.dto;

import java.time.Instant;
import java.util.List;

/**
 * Pagination envelope paired with a feature window: the observation rows plus
 * the last {@code context} values of every feature, which is exactly what the
 * forecast-service needs to rebuild a model input window.
 */
public record ObservationWindowResponse(
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last,
        String frequency,
        String unit,
        Instant referenceTimestamp,
        List<String> featureOrder,
        List<MeasurementRow> content) {
}
