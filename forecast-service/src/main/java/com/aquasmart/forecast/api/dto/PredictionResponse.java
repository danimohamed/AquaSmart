package com.aquasmart.forecast.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * One archived forecast.
 */
public record PredictionResponse(
        java.util.UUID id,
        java.util.UUID seriesId,
        String datasetKey,
        String datasetKind,
        String model,
        String modelVersion,
        String modelId,
        int sequenceLength,
        int horizon,
        String status,
        String target,
        String unit,
        Instant historyStartAt,
        Instant historyEndAt,
        Instant forecastStartAt,
        Instant forecastEndAt,
        String inputSource,
        Double inferenceLatencyMs,
        Double totalLatencyMs,
        String errorCode,
        String errorMessage,
        Instant createdAt,
        List<Value> values,
        HistoryUsed historyUsed) {

    public record Value(int step, Instant forecastAt, BigDecimal predicted, BigDecimal actual) {
    }

    /**
     * Provenance of the model input window (filled from the inference response).
     */
    public record HistoryUsed(String source, int count, Integer liveRowsAdded, String note,
                              Instant firstTimestamp, Instant lastTimestamp) {
    }
}
