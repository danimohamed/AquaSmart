package com.aquasmart.forecast.domain;

import com.aquasmart.common.api.DatasetKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * One deployable model version, mirrored from the ai-inference model registry.
 * The scaler statistics are kept here so that a prediction can be audited and
 * its input window described without calling the inference service again.
 */
@Entity
@Table(name = "model_versions",
        indexes = {
                @Index(name = "idx_model_versions_dataset", columnList = "dataset_key"),
                @Index(name = "idx_model_versions_servable",
                        columnList = "name,dataset_key,sequence_length,version")
        })
public class ModelVersion {

    @Id
    @UuidGenerator
    private UUID id;

    @Column(name = "model_key", nullable = false, length = 80)
    private String modelKey;

    @Column(nullable = false, length = 20)
    private String name;

    @Column(name = "dataset_key", nullable = false, length = 40)
    private String datasetKey;

    @Column(name = "dataset_name", nullable = false, length = 160)
    private String datasetName;

    @Enumerated(EnumType.STRING)
    @Column(name = "dataset_kind", nullable = false, length = 40)
    private DatasetKind datasetKind;

    @Column(length = 200)
    private String architecture;

    @Column(name = "sequence_length", nullable = false)
    private int sequenceLength;

    @Column(name = "forecast_horizon", nullable = false)
    private int forecastHorizon;

    /** Comma-separated feature order, exactly as the model was trained. */
    @Column(name = "feature_names", nullable = false, columnDefinition = "TEXT")
    private String featureNames;

    @Column(nullable = false, length = 120)
    private String target;

    @Column(name = "target_unit", nullable = false, length = 40)
    private String targetUnit;

    @Column(name = "scaler_kind", nullable = false, length = 20)
    private String scalerKind;

    /** JSON arrays of the training-partition mean/scale, per feature. */
    @Column(name = "scaler_mean", nullable = false, columnDefinition = "TEXT")
    private String scalerMean;

    @Column(name = "scaler_scale", nullable = false, columnDefinition = "TEXT")
    private String scalerScale;

    @Column(nullable = false, length = 40)
    private String version;

    @Column(name = "artifact_location", nullable = false, length = 400)
    private String artifactLocation;

    @Column(name = "served_by", length = 120)
    private String servedBy;

    /** JSON object with the evaluation metrics (MAE/RMSE/R2) and provenance. */
    @Column(columnDefinition = "TEXT")
    private String metrics;

    @Column(name = "trained_at")
    private Instant trainedAt;

    /** JSON object: feature name -> physical unit (from the registry). */
    @Column(name = "feature_units", columnDefinition = "TEXT")
    private String featureUnits;

    @CreationTimestamp
    @Column(name = "registered_at", nullable = false, updatable = false)
    private Instant registeredAt;

    protected ModelVersion() {
    }

    public ModelVersion(String modelKey, String name, String datasetKey, String datasetName,
                        DatasetKind datasetKind, String architecture, int sequenceLength, int forecastHorizon,
                        String featureNames, String target, String targetUnit, String scalerKind,
                        String scalerMean, String scalerScale, String version, String artifactLocation,
                        String servedBy, String metrics, Instant trainedAt,
                        java.util.Map<String, Object> featureUnits) {
        this.modelKey = modelKey;
        this.name = name;
        this.datasetKey = datasetKey;
        this.datasetName = datasetName;
        this.datasetKind = datasetKind;
        this.architecture = architecture;
        this.sequenceLength = sequenceLength;
        this.forecastHorizon = forecastHorizon;
        this.featureNames = featureNames;
        this.target = target;
        this.targetUnit = targetUnit;
        this.scalerKind = scalerKind;
        this.scalerMean = scalerMean;
        this.scalerScale = scalerScale;
        this.version = version;
        this.artifactLocation = artifactLocation;
        this.servedBy = servedBy;
        this.metrics = metrics;
        this.trainedAt = trainedAt;
        try {
            this.featureUnits = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(
                    featureUnits == null ? java.util.Map.of() : featureUnits);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            this.featureUnits = "{}";
        }
    }

    public List<String> featureList() {
        return Arrays.stream(featureNames.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    /**
     * Re-apply the metadata of the same model version (same {@code modelKey} and
     * {@code version}). Used by the registry sync: ai-inference remains the
     * source of truth, so a corrected or re-exported registry entry must be
     * reflected in the mirror instead of being silently ignored.
     */
    public void refreshFrom(ModelVersion source) {
        this.name = source.name;
        this.datasetKey = source.datasetKey;
        this.datasetName = source.datasetName;
        this.datasetKind = source.datasetKind;
        this.architecture = source.architecture;
        this.sequenceLength = source.sequenceLength;
        this.forecastHorizon = source.forecastHorizon;
        this.featureNames = source.featureNames;
        this.target = source.target;
        this.targetUnit = source.targetUnit;
        this.scalerKind = source.scalerKind;
        this.scalerMean = source.scalerMean;
        this.scalerScale = source.scalerScale;
        this.artifactLocation = source.artifactLocation;
        this.servedBy = source.servedBy;
        this.metrics = source.metrics;
        this.trainedAt = source.trainedAt;
        this.featureUnits = source.featureUnits;
    }

    public UUID getId() {
        return id;
    }

    public String getModelKey() {
        return modelKey;
    }

    public String getName() {
        return name;
    }

    public String getDatasetKey() {
        return datasetKey;
    }

    public String getDatasetName() {
        return datasetName;
    }

    public DatasetKind getDatasetKind() {
        return datasetKind;
    }

    public String getArchitecture() {
        return architecture;
    }

    public int getSequenceLength() {
        return sequenceLength;
    }

    public int getForecastHorizon() {
        return forecastHorizon;
    }

    public String getFeatureNames() {
        return featureNames;
    }

    public String getTarget() {
        return target;
    }

    public String getTargetUnit() {
        return targetUnit;
    }

    /**
     * Sampling frequency implied by the dataset (KIT and Jena are hourly, USGS
     * is daily); it is the only grid on which the model input is valid.
     */
    public String getFrequency() {
        return "usgs".equalsIgnoreCase(datasetKey) ? "P1D" : "PT1H";
    }

    public String getScalerKind() {
        return scalerKind;
    }

    public String getScalerMean() {
        return scalerMean;
    }

    public String getScalerScale() {
        return scalerScale;
    }

    public String getVersion() {
        return version;
    }

    public String getArtifactLocation() {
        return artifactLocation;
    }

    public String getServedBy() {
        return servedBy;
    }

    public String getMetrics() {
        return metrics;
    }

    public Instant getTrainedAt() {
        return trainedAt;
    }

    public String getFeatureUnits() {
        return featureUnits;
    }

    public Instant getRegisteredAt() {
        return registeredAt;
    }
}
