package com.aquasmart.forecast.service;

import com.aquasmart.common.api.PageResponse;
import com.aquasmart.common.error.BusinessRuleException;
import com.aquasmart.common.error.InvalidQueryException;
import com.aquasmart.common.error.ResourceNotFoundException;
import com.aquasmart.common.error.ServiceUnavailableException;
import com.aquasmart.forecast.api.dto.ComparisonResponse;
import com.aquasmart.forecast.api.dto.PredictionRequest;
import com.aquasmart.forecast.api.dto.PredictionResponse;
import com.aquasmart.forecast.client.AlertClient;
import com.aquasmart.forecast.client.InferenceClient;
import com.aquasmart.forecast.client.MeasurementClient;
import com.aquasmart.forecast.client.UpstreamContracts;
import com.aquasmart.forecast.domain.InputSource;
import com.aquasmart.forecast.domain.ModelVersion;
import com.aquasmart.forecast.domain.Prediction;
import com.aquasmart.forecast.domain.PredictionStatus;
import com.aquasmart.forecast.domain.PredictionValue;
import com.aquasmart.forecast.repository.PredictionRepository;
import com.aquasmart.forecast.repository.PredictionSpecifications;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Forecasting workflow: resolve the series and the compatible model version,
 * build and validate the input window, call ai-inference, archive the result and
 * (asynchronously) hand the stored forecast to alert-service.
 */
@Service
public class PredictionService {

    private static final Logger log = LoggerFactory.getLogger(PredictionService.class);
    private static final List<String> DEPLOYABLE = List.of("LSTM", "TCN");

    private final MeasurementClient measurement;
    private final InferenceClient inference;
    private final AlertClient alerts;
    private final ModelRegistryService registry;
    private final PredictionRepository predictions;
    private final PredictionStore store;

    @Value("${aquasmart.forecast.default-sequence-length:48}")
    private int defaultSequenceLength;

    public PredictionService(MeasurementClient measurement, InferenceClient inference, AlertClient alerts,
                             ModelRegistryService registry, PredictionRepository predictions, PredictionStore store) {
        this.measurement = measurement;
        this.inference = inference;
        this.alerts = alerts;
        this.registry = registry;
        this.predictions = predictions;
        this.store = store;
    }

    // ------------------------------------------------------------------ create

    /**
     * Run and archive a forecast.
     *
     * <p>Not transactional on purpose: the row is committed after each state
     * transition (PENDING -> COMPLETED/FAILED), so a failed inference leaves an
     * auditable record and a validation error leaves none. Row writes are
     * delegated to {@link PredictionStore}, an inner bean, so that the JPA
     * proxies actually apply their transactions.</p>
     */
    public PredictionResponse create(PredictionRequest request, String requestedBy) {
        long started = System.nanoTime();
        String modelName = request.model().toUpperCase(java.util.Locale.ROOT);
        if (!DEPLOYABLE.contains(modelName)) {
            throw new BusinessRuleException("MODEL_NOT_DEPLOYABLE",
                    "'" + request.model() + "' is a research comparison model. Only LSTM and TCN provide "
                            + "inference artefacts and can be served by the AI API.",
                    Map.of("deployable", DEPLOYABLE));
        }
        if (request.horizon() != null && request.horizon() != 1) {
            throw new BusinessRuleException("UNSUPPORTED_HORIZON",
                    "The LSTM/TCN artefacts are one-step-ahead models (horizon = 1). Multi-step forecasts "
                            + "would require recursive feeding and a separate validation; they are not offered.",
                    Map.of("supportedHorizon", 1, "requestedHorizon", request.horizon()));
        }

        UpstreamContracts.SeriesDto series = measurement.series(request.seriesId());
        String datasetKey = datasetKeyOf(series);
        int sequenceLength = request.sequenceLength() == null ? defaultSequenceLength : request.sequenceLength();
        if (!List.of(24, 48, 72).contains(sequenceLength)) {
            throw new InvalidQueryException("sequenceLength must be one of the trained windows: 24, 48 or 72");
        }
        ModelVersion model = registry.resolve(modelName, datasetKey, sequenceLength, request.modelId());
        WindowValidator.checkUnits(series.unit(), model);

        Prediction prediction = new Prediction(series.id() == null ? request.seriesId() : UUID.fromString(series.id()),
                model, model.getName(), model.getVersion(), datasetKey, 1, sequenceLength, null, Instant.now(),
                request.inputSource(), requestedBy, describe(request));
        prediction.describeDataset(series.variable(), series.unit());
        store.begin(prediction);

        try {
            List<Instant> predictionTimestamps;
            List<BigDecimal> values;
            double inferenceLatencyMs;
            String historySummary;
            UpstreamContracts.InferenceResponseDto response;

            if (request.inputSource() == InputSource.EXPLICIT) {
                response = predictExplicit(prediction, model, request);
                historySummary = "explicit";
            } else if (request.inputSource() == InputSource.SERIES) {
                // `beforeTimestamp` turns the request into a backtest: the window
                // ends right before that instant, so the predicted step already
                // has a measured value and can be compared (GET /comparison).
                UpstreamContracts.WindowDto window =
                        measurement.window(request.seriesId(), request.beforeTimestamp(), sequenceLength);
                WindowValidator.ValidatedWindow validated =
                        WindowValidator.fromMeasurementWindow(window, model, series.variable());
                prediction.setHistory(validated.first(), validated.last());
                response = inference.predict(model.getModelKey(), 
                        validated.timestamps().stream().map(Instant::toString).toList(),
                        validated.rows());
                historySummary = summarize(validated);
            } else {
                String referenceSource = request.inputSource() == InputSource.REFERENCE_LIVE ? "live" : "snapshot";
                try {
                    response = inference.predictFromReference(model.getModelKey(), referenceSource,
                            request.beforeTimestamp() == null ? null : request.beforeTimestamp().toString());
                } catch (com.aquasmart.common.error.UpstreamServiceException ex) {
                    // ai-inference refuses to invent missing rows of the reference
                    // series (e.g. a DST gap in the KIT snapshot): report that
                    // clearly instead of pretending the call is transient.
                    throw new BusinessRuleException("REFERENCE_WINDOW_REJECTED",
                            "ai-inference could not build a " + referenceSource + " window of "
                                    + model.getSequenceLength() + " rows for " + model.getModelKey()
                                    + ". Import the series into measurement-service to forecast from its own "
                                    + "history instead. Details: " + ex.getMessage(),
                            Map.of("referenceSource", referenceSource));
                }
                historySummary = response.historyUsed() == null ? "reference"
                        : response.historyUsed().source() + " (" + response.historyUsed().count() + " rows)";
                if (response.historyUsed() != null && response.historyUsed().firstTimestamp() != null
                        && response.historyUsed().lastTimestamp() != null) {
                    prediction.setHistory(Instant.parse(response.historyUsed().firstTimestamp()),
                            Instant.parse(response.historyUsed().lastTimestamp()));
                }
            }

            inferenceLatencyMs = response.latencyMs();
            predictionTimestamps = response.predictionTimestamps().stream().map(Instant::parse).toList();
            values = response.prediction().stream().map(WindowValidator::toDecimal).toList();            List<PredictionValue> rows = new ArrayList<>(values.size());
            for (int i = 0; i < values.size(); i++) {
                rows.add(new PredictionValue(i + 1, predictionTimestamps.get(i), values.get(i)));
            }
            double totalMs = (System.nanoTime() - started) / 1_000_000.0;
            store.complete(prediction.getId(), rows, inferenceLatencyMs, totalMs, historySummary);
            // The store wrote the managed copy; mirror the values on the detached
            // instance so the response is built without an extra re-read.
            prediction.complete(rows, inferenceLatencyMs, totalMs, historySummary);
            log.info("Prediction {} stored: {} {} seq{} horizon {} in {} ms",
                    prediction.getId(), model.getModelKey(), datasetKey, sequenceLength, values.size(), totalMs);

            alerts.evaluate(prediction.getId());
            return toResponse(prediction);
        } catch (BusinessRuleException | InvalidQueryException ex) {
            // The request was refused before or instead of a model call: the
            // archived row is removed so the history only contains real attempts.
            store.discard(prediction.getId());
            throw ex;
        } catch (ServiceUnavailableException ex) {
            store.fail(prediction.getId(), "INFERENCE_UNAVAILABLE", ex.getMessage());
            throw ex;
        } catch (com.aquasmart.common.error.UpstreamServiceException ex) {
            store.fail(prediction.getId(), "INFERENCE_REJECTED", ex.getMessage());
            throw ex;
        }
    }

    private UpstreamContracts.InferenceResponseDto predictExplicit(Prediction prediction, ModelVersion model,
                                                                   PredictionRequest request) {
        if (request.history() == null || request.history().size() != model.getSequenceLength()) {
            throw new BusinessRuleException("INVALID_EXPLICIT_HISTORY",
                    "An explicit history must contain exactly " + model.getSequenceLength() + " rows (window of "
                            + "model " + model.getModelKey() + ")",
                    Map.of("required", model.getSequenceLength(),
                            "provided", request.history() == null ? 0 : request.history().size()));
        }
        List<String> timestamps = request.history().stream().map(PredictionRequest.HistoryRow::timestamp).toList();
        List<Instant> instants;
        try {
            instants = timestamps.stream().map(Instant::parse).toList();
        } catch (java.time.format.DateTimeParseException ex) {
            throw new InvalidQueryException("history timestamps must be ISO-8601 instants: " + ex.getMessage());
        }
        WindowValidator.validateGrid(instants, model.getFrequency());
        List<String> features = model.featureList();
        List<double[]> rows = new ArrayList<>(request.history().size());
        for (PredictionRequest.HistoryRow row : request.history()) {
            if (row.values() == null || row.values().size() != features.size()) {
                throw new BusinessRuleException("INVALID_EXPLICIT_HISTORY",
                        "Every history row needs " + features.size() + " values in the order " + features,
                        Map.of("features", features));
            }
            double[] vector = new double[features.size()];
            for (int i = 0; i < features.size(); i++) {
                vector[i] = row.values().get(i);
            }
            rows.add(vector);
        }
        prediction.setHistory(instants.get(0), instants.get(instants.size() - 1));
        return inference.predict(model.getModelKey(), timestamps, rows);
    }

    private static String summarize(WindowValidator.ValidatedWindow window) {
        return "series history " + window.first() + " -> " + window.last();
    }

    private static String describe(PredictionRequest request) {
        Map<String, Object> description = new LinkedHashMap<>();
        description.put("seriesId", request.seriesId().toString());
        description.put("model", request.model());
        if (request.modelId() != null) {
            description.put("modelId", request.modelId());
        }
        if (request.sequenceLength() != null) {
            description.put("sequenceLength", request.sequenceLength());
        }
        description.put("horizon", request.horizon());
        description.put("inputSource", request.inputSource().name());
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(description);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            return "{}";
        }
    }

    /**
     * The dataset key is the series' variable-independent identity: the KIT
     * consumption dataset, the USGS Potomac dataset and the Jena proxy are
     * different keys, and a model can only be used with its own key.
     */
    public static String datasetKeyOf(UpstreamContracts.SeriesDto series) {
        String name = String.valueOf(series.datasetName()).toLowerCase(java.util.Locale.ROOT);
        if (name.contains("kit") || name.contains("water demand") || name.contains("consumption")) {
            return "instructor";
        }
        if (name.contains("jena")) {
            return "jena";
        }
        if (name.contains("usgs") || name.contains("potomac")) {
            return "usgs";
        }
        throw new BusinessRuleException("UNKNOWN_DATASET",
                "Dataset '" + series.datasetName() + "' is not one of the trained datasets (jena, usgs, instructor). "
                        + "Only the multivariate series used for training can be forecast.",
                Map.of("datasetName", String.valueOf(series.datasetName())));
    }

    // ------------------------------------------------------------------ queries

    @Transactional(readOnly = true)
    public PredictionResponse get(UUID id) {
        return toResponse(require(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<PredictionResponse> list(UUID seriesId, String status, String model, String dataset,
                                                 Instant from, Instant to, int page, int size, String sort) {
        Pageable pageable = pageable(page, size, sort);
        Specification<Prediction> spec = Specification.unrestricted();
        spec = spec.and(PredictionSpecifications.forSeries(seriesId));
        spec = spec.and(PredictionSpecifications.withStatus(parseStatus(status)));
        spec = spec.and(PredictionSpecifications.withModel(model));
        spec = spec.and(PredictionSpecifications.withDataset(dataset));
        spec = spec.and(PredictionSpecifications.createdAfter(from));
        spec = spec.and(PredictionSpecifications.createdBefore(to));
        Page<Prediction> result = predictions.findAll(spec, pageable);
        return PageResponse.from(result, this::toResponse);
    }

    @Transactional(readOnly = true)
    public PageResponse<PredictionResponse> listForSeries(UUID seriesId, String status, int page, int size,
                                                          String sort) {
        return list(seriesId, status, null, null, null, null, page, size, sort);
    }

    @Transactional(readOnly = true)
    public ComparisonResponse compare(UUID id) {
        Prediction prediction = require(id);
        if (prediction.getStatus() != PredictionStatus.COMPLETED) {
            throw new BusinessRuleException("PREDICTION_NOT_COMPLETED",
                    "Prediction " + id + " is " + prediction.getStatus() + " and cannot be compared",
                    Map.of("status", prediction.getStatus().name()));
        }
        List<Instant> instants = prediction.getValues().stream().map(PredictionValue::getForecastAt).toList();
        Instant from = instants.get(0);
        Instant to = instants.get(instants.size() - 1);
        List<UpstreamContracts.PointDto> actuals = measurement.range(prediction.getSeriesId(), from, to);
        Map<Instant, Double> byInstant = new LinkedHashMap<>();
        for (UpstreamContracts.PointDto point : actuals) {
            byInstant.put(MeasurementClient.instant(point.observedAt()), point.value());
        }
        List<ComparisonResponse.Point> points = new ArrayList<>();
        double sumAbs = 0;
        double sumSq = 0;
        double sumPct = 0;
        int compared = 0;
        int missing = 0;
        for (PredictionValue value : prediction.getValues()) {
            Double actual = byInstant.get(value.getForecastAt());
            BigDecimal predicted = value.getValue();
            if (actual == null) {
                missing++;
                points.add(new ComparisonResponse.Point(value.getStep(), value.getForecastAt(), predicted,
                        null, null));
                continue;
            }
            BigDecimal actualDecimal = BigDecimal.valueOf(actual).setScale(6, RoundingMode.HALF_UP);
            BigDecimal error = predicted.subtract(actualDecimal);
            value.recordActual(actualDecimal);
            points.add(new ComparisonResponse.Point(value.getStep(), value.getForecastAt(), predicted,
                    actualDecimal, error));
            compared++;
            sumAbs += Math.abs(error.doubleValue());
            sumSq += error.doubleValue() * error.doubleValue();
            if (actual != 0) {
                sumPct += Math.abs(error.doubleValue() / actual);
            }
        }
        Double mae = compared == 0 ? null : sumAbs / compared;
        Double rmse = compared == 0 ? null : Math.sqrt(sumSq / compared);
        Double mape = compared == 0 ? null : 100.0 * sumPct / compared;
        return new ComparisonResponse(prediction.getId(), prediction.getSeriesId(), prediction.getModelName(),
                prediction.getModelVersionTag(), prediction.getDatasetVariable(), prediction.getDatasetUnit(),
                compared, missing, mae, rmse, mape, points);
    }

    // ------------------------------------------------------------------ persistence

    /**
     * Transactional state transitions of one prediction row.
     */
    @org.springframework.stereotype.Component
    public static class PredictionStore {

        private final PredictionRepository repository;

        public PredictionStore(PredictionRepository repository) {
            this.repository = repository;
        }

        @Transactional
        public UUID begin(Prediction prediction) {
            repository.save(prediction);
            return prediction.getId();
        }

        @Transactional
        public void complete(UUID id, List<PredictionValue> values, double inferenceLatencyMs,
                             double totalLatencyMs, String historySummary) {
            Prediction prediction = repository.findById(id).orElseThrow();
            prediction.complete(values, inferenceLatencyMs, totalLatencyMs, historySummary);
            repository.save(prediction);
        }

        @Transactional
        public void fail(UUID id, String code, String message) {
            Prediction prediction = repository.findById(id).orElseThrow();
            if (prediction.getStatus() != PredictionStatus.COMPLETED) {
                prediction.fail(code, message, null);
                repository.save(prediction);
            }
        }

        @Transactional
        public void discard(UUID id) {
            repository.deleteById(id);
        }
    }

    // ------------------------------------------------------------------ helpers

    private Prediction require(UUID id) {
        return predictions.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Prediction " + id + " does not exist"));
    }

    private static PredictionStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return PredictionStatus.valueOf(status.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new InvalidQueryException("status must be PENDING, COMPLETED or FAILED");
        }
    }

    static Pageable pageable(int page, int size, String sort) {
        if (page < 0 || size < 1 || size > com.aquasmart.common.api.PaginationLimits.MAX_PAGE_SIZE) {
            throw new InvalidQueryException("page must be >= 0 and size between 1 and "
                    + com.aquasmart.common.api.PaginationLimits.MAX_PAGE_SIZE);
        }
        String[] parts = sort == null || sort.isBlank() ? new String[]{"createdAt", "desc"} : sort.split(",");
        String property = parts[0].trim();
        boolean descending = parts.length < 2 || "desc".equalsIgnoreCase(parts[1].trim());
        String field = switch (property) {
            case "createdAt", "historyEndAt", "totalLatencyMs", "inferenceLatencyMs" -> property;
            default -> "createdAt";
        };
        return PageRequest.of(page, size, Sort.by(descending ? Sort.Direction.DESC : Sort.Direction.ASC, field));
    }

    public PredictionResponse toResponse(Prediction prediction) {
        ModelVersion model = prediction.getModelVersion();
        List<PredictionResponse.Value> values = prediction.getValues().stream()
                .map(v -> new PredictionResponse.Value(v.getStep(), v.getForecastAt(), v.getValue(),
                        v.getActualValue()))
                .toList();
        Instant forecastStart = values.isEmpty() ? null : values.get(0).forecastAt();
        Instant forecastEnd = values.isEmpty() ? null : values.get(values.size() - 1).forecastAt();
        PredictionResponse.HistoryUsed historyUsed = prediction.getHistorySnapshot() == null ? null
                : new PredictionResponse.HistoryUsed(prediction.getInputSource().name(), 0, null,
                        prediction.getHistorySnapshot(), prediction.getHistoryStartAt(), prediction.getHistoryEndAt());
        return new PredictionResponse(prediction.getId(), prediction.getSeriesId(), prediction.getDatasetKey(),
                model == null ? null : model.getDatasetKind().name(), prediction.getModelName(),
                prediction.getModelVersionTag(), model == null ? null : model.getModelKey(),
                prediction.getSequenceLength(), prediction.getHorizon(), prediction.getStatus().name(),
                model == null ? null : model.getTarget(), prediction.getDatasetUnit(), prediction.getHistoryStartAt(),
                prediction.getHistoryEndAt(), forecastStart, forecastEnd, prediction.getInputSource().name(),
                prediction.getInferenceLatencyMs(), prediction.getTotalLatencyMs(), prediction.getErrorCode(),
                prediction.getErrorMessage(), prediction.getCreatedAt(), values, historyUsed);
    }
}
