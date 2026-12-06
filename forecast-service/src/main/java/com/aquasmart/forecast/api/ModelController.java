package com.aquasmart.forecast.api;

import com.aquasmart.forecast.api.dto.ModelVersionResponse;
import com.aquasmart.forecast.domain.ModelVersion;
import com.aquasmart.forecast.service.ModelRegistryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Model catalogue: the deployable versions mirrored from ai-inference.
 */
@RestController
@RequestMapping("/api/models")
@Tag(name = "Model registry", description = "Deployable LSTM/TCN versions with their training metadata")
public class ModelController {

    private final ModelRegistryService registry;

    public ModelController(ModelRegistryService registry) {
        this.registry = registry;
    }

    @GetMapping
    @Operation(summary = "List deployable model versions")
    public List<ModelVersionResponse> list() {
        return registry.catalogue().stream().map(this::toResponse).toList();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Model version metadata")
    public ResponseEntity<ModelVersionResponse> byId(@PathVariable UUID id) {
        return registry.find(id).map(this::toResponse).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/sync")
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "Synchronise the catalogue with ai-inference",
            description = "Re-imports every servable LSTM/TCN entry (feature order, scaler, metrics) from the "
                    + "AI service. Persistence and Random Forest are research comparisons and are skipped.")
    public Map<String, Object> sync() {
        ModelRegistryService.SyncResult result = registry.syncRegistry();
        return Map.of("total", result.total(), "created", result.created(), "updated", result.updated(),
                "skipped", result.skipped());
    }

    private ModelVersionResponse toResponse(ModelVersion model) {
        return new ModelVersionResponse(model.getId(), model.getModelKey(), model.getName(),
                model.getDatasetKey(), model.getDatasetName(), model.getDatasetKind().name(),
                model.getArchitecture(), model.getSequenceLength(), model.getForecastHorizon(),
                model.featureList(), model.getTarget(), model.getTargetUnit(), model.getScalerKind(),
                parseList(model.getScalerMean()), parseList(model.getScalerScale()), model.getVersion(),
                model.getServedBy(), model.getMetrics(), model.getTrainedAt(), model.getRegisteredAt());
    }

    private static List<Double> parseList(String json) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readValue(json,
                    new com.fasterxml.jackson.core.type.TypeReference<List<Double>>() {
                    });
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            return List.of();
        }
    }
}
