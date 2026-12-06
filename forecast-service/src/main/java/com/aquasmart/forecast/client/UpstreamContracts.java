package com.aquasmart.forecast.client;

/**
 * The upstream contracts consumed by the forecast-service. Records are
 * intentionally lenient (unknown JSON fields are ignored) so that upstream
 * additive changes never break this service.
 */
public final class UpstreamContracts {

    private UpstreamContracts() {
    }

    /** {@code GET /api/series/{id}} of measurement-service. */
    public record SeriesDto(String id, String datasetId, String datasetName, String datasetDescription,
                            String datasetSource, String datasetKind, String datasetKindLabel, boolean proxy,
                            boolean waterConsumption, String variable, String unit, String frequency,
                            boolean target, long observationCount, String startAt, String endAt,
                            Double valueMin, Double valueMax, Double valueMean, Double valueStddev) {
    }

    /** {@code GET /api/series/{id}/window} of measurement-service. */
    public record WindowDto(int page, int size, long totalElements, int totalPages, boolean first, boolean last,
                            String frequency, String unit, String referenceTimestamp, java.util.List<String> featureOrder,
                            java.util.List<RowDto> content) {
    }

    /** One observation row with its features in the dataset order. */
    public record RowDto(Long id, String timestamp, double value, java.util.Map<String, Double> features) {
    }

    /** {@code GET /api/series/{id}/range} of measurement-service. */
    public record PointDto(String observedAt, double value) {
    }

    /** {@code GET /api/series} of measurement-service (page envelope). */
    public record SeriesPageDto(java.util.List<SeriesDto> content, int page, int size, long totalElements,
                                int totalPages, boolean first, boolean last) {
    }

    /**
     * {@code POST /predict} response of ai-inference. The AI service publishes
     * snake_case JSON; the annotations below are the contract and must stay in
     * sync with {@code ai-inference/aquasmart_inference/main.py}.
     */
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public record InferenceResponseDto(String modelId, String name, String dataset, String datasetKind,
                                       Boolean isProxy, Boolean isWaterConsumption, String target,
                                       String targetUnit, int forecastHorizon, int sequenceLength,
                                       java.util.List<Double> prediction,
                                       java.util.List<String> predictionTimestamps, double latencyMs,
                                       String modelVersion, String scalerSource,
                                       java.util.Map<String, Object> inputChecks,
                                       HistoryUsedDto historyUsed) {

        public InferenceResponseDto(
                @com.fasterxml.jackson.annotation.JsonProperty("model_id") String modelId,
                @com.fasterxml.jackson.annotation.JsonProperty("name") String name,
                @com.fasterxml.jackson.annotation.JsonProperty("dataset") String dataset,
                @com.fasterxml.jackson.annotation.JsonProperty("dataset_kind") String datasetKind,
                @com.fasterxml.jackson.annotation.JsonProperty("is_proxy") Boolean isProxy,
                @com.fasterxml.jackson.annotation.JsonProperty("is_water_consumption") Boolean isWaterConsumption,
                @com.fasterxml.jackson.annotation.JsonProperty("target") String target,
                @com.fasterxml.jackson.annotation.JsonProperty("target_unit") String targetUnit,
                @com.fasterxml.jackson.annotation.JsonProperty("forecast_horizon") int forecastHorizon,
                @com.fasterxml.jackson.annotation.JsonProperty("sequence_length") int sequenceLength,
                @com.fasterxml.jackson.annotation.JsonProperty("prediction") java.util.List<Double> prediction,
                @com.fasterxml.jackson.annotation.JsonProperty("prediction_timestamps")
                java.util.List<String> predictionTimestamps,
                @com.fasterxml.jackson.annotation.JsonProperty("latency_ms") double latencyMs,
                @com.fasterxml.jackson.annotation.JsonProperty("model_version") String modelVersion,
                @com.fasterxml.jackson.annotation.JsonProperty("scaler_source") String scalerSource,
                @com.fasterxml.jackson.annotation.JsonProperty("input_checks")
                java.util.Map<String, Object> inputChecks,
                @com.fasterxml.jackson.annotation.JsonProperty("history_used") HistoryUsedDto historyUsed) {
            this.modelId = modelId;
            this.name = name;
            this.dataset = dataset;
            this.datasetKind = datasetKind;
            this.isProxy = isProxy;
            this.isWaterConsumption = isWaterConsumption;
            this.target = target;
            this.targetUnit = targetUnit;
            this.forecastHorizon = forecastHorizon;
            this.sequenceLength = sequenceLength;
            this.prediction = prediction;
            this.predictionTimestamps = predictionTimestamps;
            this.latencyMs = latencyMs;
            this.modelVersion = modelVersion;
            this.scalerSource = scalerSource;
            this.inputChecks = inputChecks;
            this.historyUsed = historyUsed;
        }
    }

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public record HistoryUsedDto(String source, int count, String firstTimestamp, String lastTimestamp,
                                 Integer liveRowsAppended, String liveUnavailableReason, String note) {

        public HistoryUsedDto(
                @com.fasterxml.jackson.annotation.JsonProperty("source") String source,
                @com.fasterxml.jackson.annotation.JsonProperty("count") int count,
                @com.fasterxml.jackson.annotation.JsonProperty("first_timestamp") String firstTimestamp,
                @com.fasterxml.jackson.annotation.JsonProperty("last_timestamp") String lastTimestamp,
                @com.fasterxml.jackson.annotation.JsonProperty("live_rows_appended") Integer liveRowsAppended,
                @com.fasterxml.jackson.annotation.JsonProperty("live_unavailable_reason") String liveUnavailableReason,
                @com.fasterxml.jackson.annotation.JsonProperty("note") String note) {
            this.source = source;
            this.count = count;
            this.firstTimestamp = firstTimestamp;
            this.lastTimestamp = lastTimestamp;
            this.liveRowsAppended = liveRowsAppended;
            this.liveUnavailableReason = liveUnavailableReason;
            this.note = note;
        }
    }

    /**
     * One catalogue entry of {@code GET /models} of ai-inference. The AI service
     * publishes snake_case JSON: the names below must stay in sync with
     * {@code ai-inference/aquasmart_inference/main.py} ({@code ModelSummary}).
     */
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public record InferenceModelDto(String id, String name, String dataset, String datasetKind, Boolean isProxy,
                                    String target, String targetUnit, int sequenceLength, int forecastHorizon,
                                    String version, Boolean servable, java.util.Map<String, Object> metrics) {

        public InferenceModelDto(
                @com.fasterxml.jackson.annotation.JsonProperty("id") String id,
                @com.fasterxml.jackson.annotation.JsonProperty("name") String name,
                @com.fasterxml.jackson.annotation.JsonProperty("dataset") String dataset,
                @com.fasterxml.jackson.annotation.JsonProperty("dataset_kind") String datasetKind,
                @com.fasterxml.jackson.annotation.JsonProperty("is_proxy") Boolean isProxy,
                @com.fasterxml.jackson.annotation.JsonProperty("target") String target,
                @com.fasterxml.jackson.annotation.JsonProperty("target_unit") String targetUnit,
                @com.fasterxml.jackson.annotation.JsonProperty("sequence_length") int sequenceLength,
                @com.fasterxml.jackson.annotation.JsonProperty("forecast_horizon") int forecastHorizon,
                @com.fasterxml.jackson.annotation.JsonProperty("version") String version,
                @com.fasterxml.jackson.annotation.JsonProperty("servable") Boolean servable,
                @com.fasterxml.jackson.annotation.JsonProperty("metrics") java.util.Map<String, Object> metrics) {
            this.id = id;
            this.name = name;
            this.dataset = dataset;
            this.datasetKind = datasetKind;
            this.isProxy = isProxy;
            this.target = target;
            this.targetUnit = targetUnit;
            this.sequenceLength = sequenceLength;
            this.forecastHorizon = forecastHorizon;
            this.version = version;
            this.servable = servable;
            this.metrics = metrics;
        }
    }

    public record InferenceModelsDto(int count, java.util.List<InferenceModelDto> models) {
    }

    /** Health payload of ai-inference (snake_case JSON, only the fields we use). */
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    public record InferenceHealthDto(String status, int modelsLoaded, int modelsAvailable, String version) {

        public InferenceHealthDto(
                @com.fasterxml.jackson.annotation.JsonProperty("status") String status,
                @com.fasterxml.jackson.annotation.JsonProperty("models_loaded") int modelsLoaded,
                @com.fasterxml.jackson.annotation.JsonProperty("models_available") int modelsAvailable,
                @com.fasterxml.jackson.annotation.JsonProperty("version") String version) {
            this.status = status;
            this.modelsLoaded = modelsLoaded;
            this.modelsAvailable = modelsAvailable;
            this.version = version;
        }
    }

    /** Alert evaluation request sent to alert-service. */
    public record AlertEvaluateRequest(java.util.UUID seriesId, String datasetKind, String source,
                                       java.util.UUID predictionId, String model, String modelVersion,
                                       String unit, String target, java.util.List<AlertPoint> points) {
    }

    public record AlertPoint(String timestamp, double value, String source, java.util.UUID predictionId,
                             int step, String model) {
    }
}
