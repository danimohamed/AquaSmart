package com.aquasmart.forecast.api.dto;

import java.time.Instant;
import java.util.List;

/**
 * Catalogue entry of a model version mirrored from the ai-inference registry.
 * Only LSTM and TCN versions are deployable; the research comparison models
 * (Persistence, Random Forest) are intentionally absent.
 */
public record ModelVersionResponse(
        java.util.UUID id,
        String modelId,
        String name,
        String datasetKey,
        String datasetName,
        String datasetKind,
        String architecture,
        int sequenceLength,
        int horizon,
        List<String> features,
        String target,
        String unit,
        String scalerKind,
        List<Double> scalerMean,
        List<Double> scalerScale,
        String version,
        String servedBy,
        String metrics,
        Instant trainedAt,
        Instant registeredAt) {
}
