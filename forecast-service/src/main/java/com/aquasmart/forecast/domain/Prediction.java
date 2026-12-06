package com.aquasmart.forecast.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Archived forecast request and its outcome: which model version produced it,
 * over which history window, with which latency — plus the predicted values.
 */
@Entity
@Table(name = "predictions",
        indexes = {
                @Index(name = "idx_predictions_series_created", columnList = "series_id,created_at"),
                @Index(name = "idx_predictions_created", columnList = "created_at"),
                @Index(name = "idx_predictions_status", columnList = "status"),
                @Index(name = "idx_predictions_model", columnList = "model_name,model_version")
        })
public class Prediction {

    @Id
    @UuidGenerator
    private UUID id;

    @Column(name = "series_id", nullable = false)
    private UUID seriesId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "model_version_id", nullable = false)
    private ModelVersion modelVersion;

    @Column(name = "model_name", nullable = false, length = 20)
    private String modelName;

    @Column(name = "model_version", nullable = false, length = 40)
    private String modelVersionTag;

    @Column(name = "dataset_key", nullable = false, length = 40)
    private String datasetKey;

    @Column(nullable = false)
    private int horizon;

    @Column(name = "sequence_length", nullable = false)
    private int sequenceLength;

    @Column(name = "history_start_at")
    private Instant historyStartAt;

    @Column(name = "history_end_at", nullable = false)
    private Instant historyEndAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PredictionStatus status;

    @Column(name = "inference_latency_ms")
    private Double inferenceLatencyMs;

    @Column(name = "total_latency_ms")
    private Double totalLatencyMs;

    @Enumerated(EnumType.STRING)
    @Column(name = "input_source", nullable = false, length = 40)
    private InputSource inputSource;

    @Column(name = "requested_by", length = 80)
    private String requestedBy;

    @Column(name = "dataset_variable", length = 120)
    private String datasetVariable;

    @Column(name = "dataset_unit", length = 40)
    private String datasetUnit;

    @Column(name = "request_payload", columnDefinition = "TEXT")
    private String requestPayload;

    @Column(name = "history_snapshot", columnDefinition = "TEXT")
    private String historySnapshot;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    @Column(name = "error_message", length = 1000)
    private String errorMessage;

    @OneToMany(mappedBy = "prediction", cascade = CascadeType.ALL, orphanRemoval = true,
            fetch = FetchType.LAZY)
    @OrderBy("step ASC")
    private List<PredictionValue> values = new ArrayList<>();

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Prediction() {
    }

    public Prediction(UUID seriesId, ModelVersion modelVersion, String modelName, String modelVersionTag,
                      String datasetKey, int horizon, int sequenceLength, Instant historyStartAt,
                      Instant historyEndAt, InputSource inputSource, String requestedBy,
                      String requestPayload) {
        this.seriesId = seriesId;
        this.modelVersion = modelVersion;
        this.modelName = modelName;
        this.modelVersionTag = modelVersionTag;
        this.datasetKey = datasetKey;
        this.horizon = horizon;
        this.sequenceLength = sequenceLength;
        this.historyStartAt = historyStartAt;
        this.historyEndAt = historyEndAt;
        this.inputSource = inputSource;
        this.requestedBy = requestedBy;
        this.requestPayload = requestPayload;
        this.status = PredictionStatus.PENDING;
    }

    public void complete(List<PredictionValue> values, double inferenceLatencyMs, double totalLatencyMs,
                         String historySnapshot) {
        this.values.clear();
        values.forEach(value -> {
            value.attach(this);
            this.values.add(value);
        });
        this.inferenceLatencyMs = inferenceLatencyMs;
        this.totalLatencyMs = totalLatencyMs;
        this.historySnapshot = historySnapshot;
        this.status = PredictionStatus.COMPLETED;
        this.errorCode = null;
        this.errorMessage = null;
    }

    public void setHistory(Instant start, Instant end) {
        this.historyStartAt = start;
        this.historyEndAt = end;
    }

    public void fail(String code, String message, Double totalLatencyMs) {
        this.status = PredictionStatus.FAILED;
        this.errorCode = code;
        this.errorMessage = message == null ? null : message.substring(0, Math.min(message.length(), 1000));
        this.totalLatencyMs = totalLatencyMs;
    }

    public UUID getId() {
        return id;
    }

    public UUID getSeriesId() {
        return seriesId;
    }

    public ModelVersion getModelVersion() {
        return modelVersion;
    }

    public String getModelName() {
        return modelName;
    }

    public String getModelVersionTag() {
        return modelVersionTag;
    }

    public String getDatasetKey() {
        return datasetKey;
    }

    public int getHorizon() {
        return horizon;
    }

    public int getSequenceLength() {
        return sequenceLength;
    }

    public Instant getHistoryStartAt() {
        return historyStartAt;
    }

    public Instant getHistoryEndAt() {
        return historyEndAt;
    }

    public PredictionStatus getStatus() {
        return status;
    }

    public Double getInferenceLatencyMs() {
        return inferenceLatencyMs;
    }

    public Double getTotalLatencyMs() {
        return totalLatencyMs;
    }

    public InputSource getInputSource() {
        return inputSource;
    }

    public String getRequestedBy() {
        return requestedBy;
    }

    public String getDatasetVariable() {
        return datasetVariable;
    }

    public String getDatasetUnit() {
        return datasetUnit;
    }

    public void describeDataset(String variable, String unit) {
        this.datasetVariable = variable;
        this.datasetUnit = unit;
    }

    public String getRequestPayload() {
        return requestPayload;
    }

    public String getHistorySnapshot() {
        return historySnapshot;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public List<PredictionValue> getValues() {
        return values;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
