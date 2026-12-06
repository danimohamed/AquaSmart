package com.aquasmart.forecast.client;

import com.aquasmart.common.error.ResourceNotFoundException;
import com.aquasmart.common.error.ServiceUnavailableException;
import com.aquasmart.forecast.client.UpstreamContracts.PointDto;
import com.aquasmart.forecast.client.UpstreamContracts.SeriesDto;
import com.aquasmart.forecast.client.UpstreamContracts.WindowDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.List;

/**
 * Read-only client of measurement-service (series metadata, feature windows,
 * measured values inside a range).
 */
@Component
public class MeasurementClient {

    private final RestClient restClient;

    public MeasurementClient(RestClient.Builder builder,
                             @Value("${aquasmart.clients.measurement.base-url}") String baseUrl,
                             @Value("${aquasmart.clients.measurement.username:}") String username,
                             @Value("${aquasmart.clients.measurement.password:}") String password) {
        RestClient.Builder client = builder.baseUrl(baseUrl);
        if (username != null && !username.isBlank()) {
            String token = Base64.getEncoder().encodeToString(
                    (username + ":" + (password == null ? "" : password)).getBytes(StandardCharsets.UTF_8));
            client = client.defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + token);
        }
        this.restClient = client.build();
    }

    public SeriesDto series(java.util.UUID seriesId) {
        try {
            SeriesDto dto = restClient.get()
                    .uri("/api/series/{id}", seriesId)
                    .retrieve()
                    .body(SeriesDto.class);
            if (dto == null) {
                throw new ResourceNotFoundException("Measurement series " + seriesId + " is unknown");
            }
            return dto;
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound ex) {
            throw new ResourceNotFoundException("Measurement series " + seriesId + " is unknown");
        } catch (org.springframework.web.client.ResourceAccessException ex) {
            throw new ServiceUnavailableException("UPSTREAM_UNAVAILABLE",
                    "measurement-service is unreachable: " + ex.getClass().getSimpleName(),
                    java.util.Map.of("service", "measurement-service"));
        } catch (org.springframework.web.client.RestClientResponseException ex) {
            throw new com.aquasmart.common.error.UpstreamServiceException(
                    "measurement-service answered " + ex.getStatusCode(), ex);
        }
    }

    /**
     * The last {@code size} observations before {@code before} (exclusive), oldest first.
     */
    public WindowDto window(java.util.UUID seriesId, Instant before, int size) {
        return get("/api/series/{id}/window?size={size}&sort=asc&before={before}", seriesId, size, before);
    }

    /**
     * Lightweight reachability probe used by the health endpoint.
     */
    public UpstreamContracts.SeriesPageDto probe() {
        try {
            return restClient.get().uri("/api/series?size=1").retrieve().body(UpstreamContracts.SeriesPageDto.class);
        } catch (RuntimeException ex) {
            throw new com.aquasmart.common.error.ServiceUnavailableException("UPSTREAM_UNAVAILABLE",
                    "measurement-service probe failed: " + ex.getClass().getSimpleName(), java.util.Map.of());
        }
    }

    /**
     * All measured values in {@code [from, to]} (used by the comparison endpoint).
     */
    public List<PointDto> range(java.util.UUID seriesId, Instant from, Instant to) {
        PointDto[] points = restClient.get()
                .uri("/api/series/{id}/range?from={from}&to={to}", seriesId, from, to)
                .retrieve()
                .body(PointDto[].class);
        return points == null ? List.of() : List.of(points);
    }

    private WindowDto get(String template, java.util.UUID seriesId, int size, Instant before) {
        try {
            WindowDto dto = restClient.get()
                    .uri(template, seriesId, size, before)
                    .retrieve()
                    .body(WindowDto.class);
            if (dto == null) {
                throw new ServiceUnavailableException("UPSTREAM_EMPTY_RESPONSE",
                        "measurement-service returned no window", java.util.Map.of());
            }
            return dto;
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound ex) {
            throw new ResourceNotFoundException("Measurement series " + seriesId + " is unknown");
        } catch (org.springframework.web.client.ResourceAccessException ex) {
            throw new ServiceUnavailableException("UPSTREAM_UNAVAILABLE",
                    "measurement-service is unreachable: " + ex.getClass().getSimpleName(),
                    java.util.Map.of("service", "measurement-service"));
        } catch (org.springframework.web.client.RestClientResponseException ex) {
            throw new com.aquasmart.common.error.UpstreamServiceException(
                    "measurement-service answered " + ex.getStatusCode(), ex);
        }
    }

    /**
     * Timestamps arrive as ISO-8601 strings; reject anything else explicitly.
     */
    public static Instant instant(String value) {
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ex) {
            throw new com.aquasmart.common.error.UpstreamServiceException(
                    "measurement-service returned a non-ISO timestamp: " + value, ex);
        }
    }

    static HttpStatusCode statusOf(Exception ex) {
        return ex instanceof org.springframework.web.client.RestClientResponseException r
                ? r.getStatusCode() : null;
    }
}
