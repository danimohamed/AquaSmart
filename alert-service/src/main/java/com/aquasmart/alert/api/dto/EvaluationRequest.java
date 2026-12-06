package com.aquasmart.alert.api.dto;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;
import java.util.UUID;

/**
 * Request sent by forecast-service (and by the internal evaluator) to check a
 * set of points against the rules of a series.
 */
public record EvaluationRequest(
        UUID seriesId,
        String datasetKind,
        String source,
        UUID predictionId,
        String model,
        String modelVersion,
        String unit,
        String target,
        @NotEmpty List<EvaluationPoint> points) {

    public record EvaluationPoint(String timestamp, Double value, String source, UUID predictionId,
                                  Integer step, String model) {
    }
}
