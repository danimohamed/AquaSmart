package com.aquasmart.alert.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Read access to measurement-service (series metadata, measured points) and to
 * forecast-service (stored predictions).
 */
@Component
public class UpstreamClients {

    public record SeriesDto(String id, String datasetName, String datasetKind, String variable, String unit,
                            String frequency, boolean target, long observationCount, String endAt) {
    }

    public record PointDto(String observedAt, Double value) {
    }

    public record PredictionValueDto(int step, String forecastAt, java.math.BigDecimal predicted,
                                     java.math.BigDecimal actual) {
    }

    public record PredictionDto(String id, String seriesId, String datasetKey, String datasetKind, String model,
                                String modelVersion, String modelId, String status, String unit,
                                List<PredictionValueDto> values) {
    }

    private record PredictionPageDto(List<PredictionDto> content, long totalElements) {
    }

    private final RestClient measurement;
    private final RestClient forecast;
    private final boolean measurementConfigured;

    public UpstreamClients(RestClient.Builder builder,
                           @Value("${aquasmart.clients.measurement.base-url:}") String measurementUrl,
                           @Value("${aquasmart.clients.measurement.username:}") String measurementUser,
                           @Value("${aquasmart.clients.measurement.password:}") String measurementPassword,
                           @Value("${aquasmart.clients.forecast.base-url:}") String forecastUrl,
                           @Value("${aquasmart.clients.forecast.username:}") String forecastUser,
                           @Value("${aquasmart.clients.forecast.password:}") String forecastPassword) {
        this.measurement = build(builder, measurementUrl, measurementUser, measurementPassword);
        this.forecast = build(builder, forecastUrl, forecastUser, forecastPassword);
        this.measurementConfigured = measurementUrl != null && !measurementUrl.isBlank();
    }

    private static RestClient build(RestClient.Builder builder, String baseUrl, String user, String password) {
        RestClient.Builder client = builder.clone().baseUrl(baseUrl == null || baseUrl.isBlank()
                ? "http://localhost" : baseUrl);
        if (user != null && !user.isBlank()) {
            String token = Base64.getEncoder().encodeToString(
                    (user + ":" + (password == null ? "" : password)).getBytes(StandardCharsets.UTF_8));
            client = client.defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + token);
        }
        return client.build();
    }

    public boolean measurementConfigured() {
        return measurementConfigured;
    }

    public SeriesDto series(java.util.UUID seriesId) {
        return measurement.get().uri("/api/series/{id}", seriesId).retrieve().body(SeriesDto.class);
    }

    public List<PointDto> measuredPoints(java.util.UUID seriesId, Instant from, Instant to) {
        PointDto[] points = measurement.get().uri("/api/series/{id}/range?from={from}&to={to}", seriesId, from, to)
                .retrieve().body(PointDto[].class);
        return points == null ? List.of() : List.of(points);
    }

    public PredictionDto prediction(java.util.UUID predictionId) {
        return forecast.get().uri("/api/predictions/{id}", predictionId).retrieve().body(PredictionDto.class);
    }

    /**
     * Predictions stored after {@code since} (used by the polling evaluation).
     */
    public List<PredictionDto> predictionsSince(Instant since) {
        PredictionPageDto page = forecast.get()
                .uri("/api/predictions?from={from}&size=100&sort=createdAt,asc", since)
                .retrieve().body(PredictionPageDto.class);
        return page == null || page.content() == null ? List.of() : page.content();
    }

    public Map<String, Object> forecastHealth() {
        return forecast.get().uri("/actuator/health").retrieve().body(Map.class);
    }
}
