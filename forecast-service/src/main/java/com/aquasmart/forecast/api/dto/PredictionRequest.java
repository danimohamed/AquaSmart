package com.aquasmart.forecast.api.dto;

import com.aquasmart.forecast.domain.InputSource;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Forecasting request.
 *
 * <ul>
 *   <li>{@code seriesId} — the measurement series to forecast;</li>
 *   <li>{@code model} — {@code LSTM} or {@code TCN} (the comparison models are not deployable);</li>
 *   <li>{@code modelId} — optional explicit registry version id (e.g. {@code tcn-instructor-seq48-v1}),
 *       checked against the chosen model and series dataset;</li>
 *   <li>{@code sequenceLength} — input window (24, 48 or 72 timesteps; the trained models are one-step-ahead);</li>
 *   <li>{@code horizon} — must be 1: the models predict exactly one step ahead;</li>
 *   <li>{@code inputSource} — {@code SERIES} (default) or {@code REFERENCE_SNAPSHOT}/{@code REFERENCE_LIVE}
 *       (USGS snapshot extended with live NWIS values);</li>
 *   <li>{@code history} — optional explicit window (requires {@code inputSource=EXPLICIT}).</li>
 * </ul>
 */
public record PredictionRequest(
        @NotNull UUID seriesId,
        @NotBlank @Pattern(regexp = "(?i)LSTM|TCN", message = "must be LSTM or TCN") String model,
        String modelId,
        @Min(24) @Max(72) Integer sequenceLength,
        @Min(1) @Max(1) Integer horizon,
        InputSource inputSource,
        Instant beforeTimestamp,
        List<HistoryRow> history) {

    public record HistoryRow(@NotBlank String timestamp, List<Double> values) {
    }

    public PredictionRequest {
        if (horizon == null) {
            horizon = 1;
        }
        if (inputSource == null) {
            inputSource = history != null ? InputSource.EXPLICIT : InputSource.SERIES;
        }
    }
}
