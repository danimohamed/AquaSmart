package com.aquasmart.forecast.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Actual-versus-predicted comparison of one forecast. The series only forecasts
 * one step per call, so the comparison is usually a single point, but the shape
 * supports a longer horizon for completeness.
 */
public record ComparisonResponse(
        UUID predictionId,
        UUID seriesId,
        String model,
        String modelVersion,
        String target,
        String unit,
        int comparedPoints,
        int missingActualPoints,
        Double mae,
        Double rmse,
        Double mape,
        List<Point> points) {

    public record Point(int step, Instant forecastAt, BigDecimal predicted, BigDecimal actual, BigDecimal error) {
    }
}
