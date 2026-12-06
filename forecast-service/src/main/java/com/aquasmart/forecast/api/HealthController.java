package com.aquasmart.forecast.api;

import com.aquasmart.common.error.ServiceUnavailableException;
import com.aquasmart.forecast.client.InferenceClient;
import com.aquasmart.forecast.client.MeasurementClient;
import com.aquasmart.forecast.client.UpstreamContracts;
import com.aquasmart.forecast.repository.PredictionRepository;
import com.aquasmart.forecast.service.ModelRegistryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Dependency health report consumed by the dashboard "system health" page.
 * The actuator health endpoint only describes this service; this one probes the
 * upstreams and reports what the UI needs (models available, reference coverage).
 */
@RestController
@RequestMapping("/api/health")
@Tag(name = "Health", description = "Aggregated dependency health")
public class HealthController {

    private final InferenceClient inference;
    private final MeasurementClient measurement;
    private final ModelRegistryService registry;
    private final PredictionRepository predictions;

    public HealthController(InferenceClient inference, MeasurementClient measurement, ModelRegistryService registry,
                            PredictionRepository predictions) {
        this.inference = inference;
        this.measurement = measurement;
        this.registry = registry;
        this.predictions = predictions;
    }

    @GetMapping
    @Operation(summary = "Aggregated health of forecast-service and its dependencies")
    public Map<String, Object> health() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("service", "forecast-service");
        out.put("timestamp", Instant.now().toString());
        out.put("modelsRegistered", registry.catalogue().size());

        Map<String, Object> inferenceHealth = new LinkedHashMap<>();
        try {
            UpstreamContracts.InferenceHealthDto dto = inference.health();
            inferenceHealth.put("status", dto.status());
            inferenceHealth.put("modelsAvailable", dto.modelsAvailable());
            inferenceHealth.put("version", dto.version());
        } catch (ServiceUnavailableException ex) {
            inferenceHealth.put("status", "unavailable");
            inferenceHealth.put("error", ex.getMessage());
        } catch (RuntimeException ex) {
            inferenceHealth.put("status", "error");
            inferenceHealth.put("error", ex.getMessage());
        }
        out.put("aiInference", inferenceHealth);

        Map<String, Object> measurementHealth = new LinkedHashMap<>();
        try {
            UpstreamContracts.SeriesPageDto page = measurement.probe();
            measurementHealth.put("status", "ok");
            measurementHealth.put("seriesCount", page == null ? 0 : page.totalElements());
        } catch (RuntimeException ex) {
            measurementHealth.put("status", "unavailable");
            measurementHealth.put("error", ex.getMessage());
        }
        out.put("measurement", measurementHealth);

        Map<String, Object> predictionsSummary = new LinkedHashMap<>();
        predictionsSummary.put("total", predictions.count());
        predictionsSummary.put("completed", predictions.countByStatus(
                com.aquasmart.forecast.domain.PredictionStatus.COMPLETED));
        predictionsSummary.put("failed", predictions.countByStatus(
                com.aquasmart.forecast.domain.PredictionStatus.FAILED));
        out.put("predictions", predictionsSummary);
        out.put("instance", UUID.randomUUID().toString().substring(0, 8));
        return out;
    }
}
