package com.aquasmart.measurement.api.dto;

import java.util.List;
import java.util.UUID;

/**
 * Metadata of a dataset and its variables, as published by
 * {@code GET /api/datasets}. Consumed by alert-service to know the target
 * variable and unit of a series.
 */
public record DatasetResponse(
        UUID id,
        String name,
        String description,
        String source,
        List<SeriesResponse> series) {
}
