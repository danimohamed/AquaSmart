package com.aquasmart.forecast.service;

import com.aquasmart.common.api.DatasetKind;
import com.aquasmart.common.error.BusinessRuleException;
import com.aquasmart.common.error.ServiceUnavailableException;
import com.aquasmart.forecast.client.InferenceClient;
import com.aquasmart.forecast.client.UpstreamContracts;
import com.aquasmart.forecast.domain.ModelVersion;
import com.aquasmart.forecast.repository.ModelVersionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Local mirror of the ai-inference model registry.
 *
 * <p>The registry owned by ai-inference is the source of truth; this service
 * imports it (at startup and on demand) so that every prediction row can
 * reference a version, and so that the compatible (model, dataset, window)
 * combinations can be validated without a network round-trip.</p>
 *
 * <p>The full registry entries are fetched from {@code GET /models}; the scaler
 * statistics are not duplicated here, but the recorded metrics, feature order
 * and target unit are, which is what compatibility checks need.</p>
 */
@Service
public class ModelRegistryService {

    private static final Logger log = LoggerFactory.getLogger(ModelRegistryService.class);
    private static final List<String> DEPLOYABLE = List.of("LSTM", "TCN");

    private final InferenceClient inference;
    private final ModelVersionRepository repository;
    private final ObjectMapper mapper;
    private final boolean importOnStartup;

    public ModelRegistryService(InferenceClient inference, ModelVersionRepository repository,
                                ObjectMapper mapper,
                                @org.springframework.beans.factory.annotation.Value(
                                        "${aquasmart.registry.import-on-startup:true}") boolean importOnStartup) {
        this.inference = inference;
        this.repository = repository;
        this.mapper = mapper;
        this.importOnStartup = importOnStartup;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void importAtStartup() {
        if (!importOnStartup) {
            return;
        }
        try {
            SyncResult result = syncRegistry();
            log.info("Model registry imported: {} entries ({} new)", result.total(), result.created());
        } catch (RuntimeException ex) {
            log.warn("Model registry import skipped at startup ({}). The catalogue can be synchronised later "
                    + "with POST /api/models/sync.", ex.getMessage());
        }
    }

    /**
     * Result of one synchronisation.
     */
    public record SyncResult(int total, int created, int updated, List<String> skipped) {
    }

    /**
     * Pull the catalogue from ai-inference and upsert the deployable models.
     */
    @Transactional
    public SyncResult syncRegistry() {
        List<UpstreamContracts.InferenceModelDto> models;
        try {
            models = inference.models();
        } catch (ServiceUnavailableException ex) {
            throw ex;
        }
        if (models.isEmpty()) {
            throw new ServiceUnavailableException("TOPOLOGY_EMPTY",
                    "ai-inference reported no model; the registry cannot be imported",
                    Map.of("service", "ai-inference"));
        }
        int created = 0;
        int updated = 0;
        List<String> skipped = new ArrayList<>();
        for (UpstreamContracts.InferenceModelDto model : models) {
            if (model.id() == null || model.name() == null
                    || !DEPLOYABLE.contains(model.name().toUpperCase(Locale.ROOT))) {
                skipped.add(model.id() == null ? String.valueOf(model.name()) : model.id());
                continue;
            }
            if (Boolean.FALSE.equals(model.servable())) {
                skipped.add(model.id());
                continue;
            }
            Optional<ModelVersion> existing = repository.findByModelKeyAndVersion(model.id(), model.version());
            if (existing.isPresent()) {
                // ai-inference is the source of truth: refresh the mirror instead
                // of keeping possibly stale (or previously broken) metadata.
                existing.get().refreshFrom(toEntity(model));
                updated++;
                continue;
            }
            repository.save(toEntity(model));
            created++;
        }
        return new SyncResult(models.size(), created, updated, skipped);
    }

    /**
     * Build the local row from the full registry entry. The feature order and the
     * scaler must come from ai-inference (they are the training artefacts), never
     * from a guess in this service.
     */
    private ModelVersion toEntity(UpstreamContracts.InferenceModelDto compact) {
        Map<String, Object> full;
        try {
            full = inference.modelDetail(compact.id());
        } catch (RuntimeException ex) {
            log.warn("Could not fetch the full registry entry for {}: {}", compact.id(), ex.getMessage());
            throw ex;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> scaler = full.get("scaler") instanceof Map<?, ?> s ? (Map<String, Object>) s : Map.of();
        String metricsJson;
        try {
            metricsJson = mapper.writeValueAsString(full.getOrDefault("metrics", compact.metrics() == null
                    ? Map.of() : compact.metrics()));
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            metricsJson = "{}";
        }
        try {
            Map<?, ?> units = full.get("feature_units") instanceof Map<?, ?> u ? u : Map.of();
            @SuppressWarnings("unchecked")
            Map<String, Object> vocabulary = units.isEmpty() ? Map.of() : new LinkedHashMap<>();
            if (!units.isEmpty()) {
                units.forEach((k, v) -> vocabulary.put(String.valueOf(k), v));
            }
            List<?> features = (List<?>) full.getOrDefault("feature_names", List.of());
            String featureOrder = String.join(",", features.stream().map(String::valueOf).toList());
            String mean = mapper.writeValueAsString(scaler.getOrDefault("mean", List.of()));
            String scale = mapper.writeValueAsString(scaler.getOrDefault("scale", List.of()));
            String architecture = String.valueOf(full.getOrDefault("architecture", compact.name()));
            String datasetKey = String.valueOf(full.getOrDefault("dataset", compact.dataset()));
            DatasetKind kind = datasetKind(String.valueOf(full.getOrDefault("dataset_kind", compact.datasetKind())),
                    datasetKey);
            Instant trainedAt = parseInstant(full.get("trained_at"));
            return new ModelVersion(compact.id(), compact.name().toUpperCase(Locale.ROOT), datasetKey,
                    String.valueOf(full.getOrDefault("dataset_name", datasetKey)), kind, architecture,
                    compact.sequenceLength(), compact.forecastHorizon(), featureOrder,
                    String.valueOf(full.getOrDefault("target", compact.target())),
                    String.valueOf(full.getOrDefault("target_unit", compact.targetUnit())),
                    String.valueOf(scaler.getOrDefault("kind", "standard")), mean, scale,
                    compact.version(), "ai-inference:/models/" + compact.id(), "ai-inference",
                    metricsJson, trainedAt, vocabulary);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Could not serialise scaler statistics for " + compact.id(), ex);
        }
    }

    private static Instant parseInstant(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Instant.parse(String.valueOf(value));
        } catch (java.time.format.DateTimeParseException ex) {
            try {
                return java.time.OffsetDateTime.parse(String.valueOf(value)).toInstant();
            } catch (java.time.format.DateTimeParseException ignored) {
                return null;
            }
        }
    }

    /**
     * Map the ai-inference dataset kind to the shared enum. Jena is a proxy,
     * USGS a hydrologic observation and the KIT dataset real consumption.
     */
    public static DatasetKind datasetKind(String kind, String dataset) {
        String key = String.valueOf(dataset == null ? "" : dataset).toLowerCase(Locale.ROOT);
        String k = String.valueOf(kind == null ? "" : kind).toLowerCase(Locale.ROOT);
        if (k.contains("consumption") || key.contains("instructor") || key.contains("kit")) {
            return DatasetKind.WATER_CONSUMPTION;
        }
        if (k.contains("proxy") || key.contains("jena")) {
            return DatasetKind.METEOROLOGICAL_PROXY;
        }
        return DatasetKind.RIVER_DISCHARGE;
    }

    // ------------------------------------------------------------------ lookup

    @Transactional(readOnly = true)
    public List<ModelVersion> catalogue() {
        return repository.findAllByOrderByNameAscDatasetKeyAscSequenceLengthAsc();
    }

    @Transactional(readOnly = true)
    public Optional<ModelVersion> find(UUID id) {
        return repository.findById(id);
    }

    /**
     * Resolve the model version for a request.
     *
     * @param modelName      LSTM or TCN
     * @param datasetKey     the series' dataset key (e.g. {@code instructor})
     * @param sequenceLength input window length
     * @param modelId        optional explicit id; it must match the other criteria
     */
    @Transactional(readOnly = true)
    public ModelVersion resolve(String modelName, String datasetKey, int sequenceLength, String modelId) {
        if (modelId != null && !modelId.isBlank()) {
            Optional<ModelVersion> byId = repository.findByModelKeyAndVersion(modelId.trim(), "1.0.0");
            if (byId.isEmpty()) {
                byId = repository.findAll().stream().filter(m -> m.getModelKey().equals(modelId.trim())).findFirst();
            }
            ModelVersion found = byId.orElseThrow(() -> new BusinessRuleException("UNKNOWN_MODEL",
                    "No model version '" + modelId + "' exists in the registry",
                    Map.of("available", repository.findAll().stream().map(ModelVersion::getModelKey).toList())));
            assertCompatible(found, modelName, datasetKey, sequenceLength);
            return found;
        }
        return repository.findAll().stream()
                .filter(m -> m.getName().equalsIgnoreCase(modelName))
                .filter(m -> m.getDatasetKey().equals(datasetKey))
                .filter(m -> m.getSequenceLength() == sequenceLength)
                .findFirst()
                .orElseThrow(() -> new BusinessRuleException("INCOMPATIBLE_MODEL",
                        "No " + modelName + " model with a " + sequenceLength + "-step window is registered "
                                + "for dataset '" + datasetKey + "'. Deployable models: LSTM/TCN on jena, usgs "
                                + "and instructor; Persistence and Random Forest remain research comparisons.",
                        incompatibleDetails(modelName, datasetKey, sequenceLength)));
    }

    private void assertCompatible(ModelVersion version, String modelName, String datasetKey, int sequenceLength) {
        if (!version.getName().equalsIgnoreCase(modelName)
                || !version.getDatasetKey().equals(datasetKey)
                || version.getSequenceLength() != sequenceLength) {
            throw new BusinessRuleException("INCOMPATIBLE_MODEL",
                    "Model '" + version.getModelKey() + "' (" + version.getName() + ", dataset "
                            + version.getDatasetKey() + ", window " + version.getSequenceLength()
                            + ") is not compatible with the requested " + modelName + " / " + datasetKey
                            + " / window " + sequenceLength + ". A model may only be applied to the dataset, "
                            + "feature order and scaler it was trained with.",
                    incompatibleDetails(modelName, datasetKey, sequenceLength));
        }
    }

    private Map<String, Object> incompatibleDetails(String modelName, String datasetKey, int sequenceLength) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("requested", Map.of("model", modelName, "dataset", datasetKey,
                "sequenceLength", sequenceLength));
        details.put("available", catalogue().stream()
                .map(m -> m.getName() + ":" + m.getDatasetKey() + ":seq" + m.getSequenceLength()).toList());
        return details;
    }
}
