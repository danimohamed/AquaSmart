package com.aquasmart.measurement.api.dto;

import java.time.Instant;
import java.util.List;

/**
 * Computed statistics of a series over a (possibly filtered) range. All values
 * are computed from the stored observations with a single SQL aggregation; the
 * export is labelled as derived data, never as a research artefact.
 */
public record SeriesStatistics(
        java.util.UUID seriesId,
        String variable,
        String unit,
        Instant from,
        Instant to,
        long count,
        Instant firstObservation,
        Instant lastObservation,
        Double min,
        Double max,
        Double mean,
        Double stddev,
        Double median,
        Double p05,
        Double p95,
        List<SeriesPoint> latest) {

    public record SeriesPoint(Instant timestamp, double value) {
    }
}
