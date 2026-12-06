package com.aquasmart.measurement.service;

import com.aquasmart.common.api.DatasetKind;
import com.aquasmart.common.api.PageResponse;
import com.aquasmart.common.error.BusinessRuleException;
import com.aquasmart.common.error.InvalidImportException;
import com.aquasmart.common.error.InvalidQueryException;
import com.aquasmart.common.error.ResourceNotFoundException;
import com.aquasmart.measurement.api.dto.DatasetResponse;
import com.aquasmart.measurement.api.dto.ImportRequest;
import com.aquasmart.measurement.api.dto.ImportResult;
import com.aquasmart.measurement.api.dto.ImportedSeries;
import com.aquasmart.measurement.api.dto.MeasurementRow;
import com.aquasmart.measurement.api.dto.ObservationPoint;
import com.aquasmart.measurement.api.dto.ObservationWindowResponse;
import com.aquasmart.measurement.api.dto.SeriesResponse;
import com.aquasmart.measurement.api.dto.SeriesStatistics;
import com.aquasmart.measurement.domain.Dataset;
import com.aquasmart.measurement.domain.Frequency;
import com.aquasmart.measurement.domain.ImportJob;
import com.aquasmart.measurement.domain.MeasurementSeries;
import com.aquasmart.measurement.domain.Observation;
import com.aquasmart.measurement.repository.DatasetRepository;
import com.aquasmart.measurement.repository.ImportJobRepository;
import com.aquasmart.measurement.repository.MeasurementSeriesRepository;
import com.aquasmart.measurement.repository.ObservationAggregate;
import com.aquasmart.measurement.repository.ObservationRepository;
import com.aquasmart.measurement.repository.SeriesSpecifications;
import com.aquasmart.measurement.service.imports.CsvTableParser;
import com.aquasmart.measurement.service.imports.JsonTableParser;
import com.aquasmart.measurement.service.imports.MeasurementValidator;
import com.aquasmart.measurement.service.imports.ParsedTable;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Application service behind the measurement REST API: import, series
 * metadata, paginated observation retrieval and statistics.
 */
@Service
public class MeasurementService {

    private static final Logger log = LoggerFactory.getLogger(MeasurementService.class);
    private static final int MAX_STATISTICS_POINTS = 2_000_000;

    private final DatasetRepository datasets;
    private final MeasurementSeriesRepository seriesRepository;
    private final ObservationRepository observations;
    private final ImportJobRepository importJobs;
    private final ObjectMapper objectMapper;

    public MeasurementService(DatasetRepository datasets,
                              MeasurementSeriesRepository seriesRepository,
                              ObservationRepository observations,
                              ImportJobRepository importJobs,
                              ObjectMapper objectMapper) {
        this.datasets = datasets;
        this.seriesRepository = seriesRepository;
        this.observations = observations;
        this.importJobs = importJobs;
        this.objectMapper = objectMapper;
    }

    // ------------------------------------------------------------------ import

    /**
     * Import a multipart upload. CSV files are accepted for every dataset; JSON
     * works with the same contract.
     */
    @Transactional
    public ImportResult importData(org.springframework.web.multipart.MultipartFile file, ImportRequest request)
            throws java.io.IOException {
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        String type = file.getContentType() == null ? "" : file.getContentType();
        boolean json = name.toLowerCase(Locale.ROOT).endsWith(".json") || type.contains("json");
        return importData(request, name.isBlank() ? null : name, json,
                new String(file.getBytes(), java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * Import a JSON request body: {@code content} is either the measurement
     * document as a JSON string or as an already-parsed JSON object.
     */
    @Transactional
    public ImportResult importJson(ImportRequest request, String fileName, Object content) {
        String payload;
        try {
            payload = content instanceof String text ? text : objectMapper.writeValueAsString(content);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new com.aquasmart.common.error.InvalidImportException(
                    "The JSON payload could not be serialised", Map.of("violations", List.of()));
        }
        return importData(request, fileName == null ? "request-body.json" : fileName, true, payload);
    }

    /**
     * Validate and persist an uploaded measurement file. The operation is
     * atomic: an invalid file leaves the database untouched and nothing is
     * interpolated or imputed on import.
     */
    @Transactional
    public ImportResult importData(ImportRequest request, String fileName, boolean json, String content) {
        MeasurementValidator.requireText(request.datasetName(), "datasetName");
        MeasurementValidator.requireText(request.datasetKind(), "datasetKind");
        MeasurementValidator.requireText(request.targetVariable(), "targetVariable");
        MeasurementValidator.requireText(request.unit(), "unit");
        MeasurementValidator.requireText(request.frequency(), "frequency");
        if (request.unit().length() > 40) {
            throw violation("unit", "must be at most 40 characters");
        }

        DatasetKind kind = DatasetKind.fromSlug(request.datasetKind());
        Frequency frequency = parseFrequency(request.frequency());

        ParsedTable table = json
                ? JsonTableParser.parse(content, objectMapper)
                : CsvTableParser.parse(content, Boolean.TRUE.equals(request.skipInvalidRows())
                        ? CsvTableParser.Options.lenient() : CsvTableParser.Options.STRICT);
        if (request.source() != null && request.source().length() > 200) {
            throw violation("source", "must be at most 200 characters");
        }

        List<String> variables = table.variables();
        if (!variables.contains(request.targetVariable())) {
            throw new InvalidImportException(
                    "Target variable '" + request.targetVariable() + "' is not a column of the file",
                    Map.of("violations", List.of(new MeasurementValidator.ImportViolation(1, "targetVariable",
                            "Available columns: " + variables))));
        }

        List<Instant> timestamps = table.rows().stream().map(ParsedTable.Row::timestamp).toList();
        MeasurementValidator.GridCheck grid = MeasurementValidator.validateGrid(timestamps, frequency,
                Boolean.TRUE.equals(request.allowDstGap()));

        List<ParsedTable.Row> rows = table.rows();
        Instant start = request.startTime();
        Instant end = request.endTime();
        if (start != null || end != null) {
            rows = rows.stream()
                    .filter(r -> (start == null || !r.timestamp().isBefore(start))
                            && (end == null || !r.timestamp().isAfter(end)))
                    .toList();
            if (rows.isEmpty()) {
                throw new InvalidImportException("No observation lies inside the requested start/end range",
                        Map.of("startTime", String.valueOf(start), "endTime", String.valueOf(end)));
            }
        }

        Dataset dataset = upsertDataset(request, kind);

        // Every conflict is detected before the first write, so a rejected
        // upload never leaves a partially imported dataset behind.
        List<MeasurementSeries> targets = new ArrayList<>(variables.size());
        for (String variable : variables) {
            MeasurementSeries series = seriesRepository
                    .findByDatasetIdAndVariable(dataset.getId(), variable)
                    .orElseGet(() -> seriesRepository.save(new MeasurementSeries(dataset, variable,
                            request.unit().trim(), kind, frequency, variable.equals(request.targetVariable()))));
            if (!series.getUnit().equals(request.unit().trim())) {
                throw new BusinessRuleException("UNIT_CONFLICT",
                        "Series '" + variable + "' already exists with unit '" + series.getUnit()
                                + "' but the import declares '" + request.unit() + "'",
                        Map.of("seriesId", series.getId(), "existingUnit", series.getUnit(),
                                "requestedUnit", request.unit()));
            }
            if (series.getFrequency() != frequency) {
                throw new BusinessRuleException("FREQUENCY_CONFLICT",
                        "Series '" + variable + "' already exists with frequency " + series.getFrequency()
                                + " but the import declares " + frequency,
                        Map.of("seriesId", series.getId(), "existingFrequency", series.getFrequency(),
                                "requestedFrequency", frequency, "decision",
                                "Create a new dataset for a differently sampled series: a series is a single frequency grid."));
            }
            targets.add(series);
        }

        ImportJob job = importJobs.save(new ImportJob(request.datasetName().trim(),
                json ? "JSON" : "CSV", fileName, kind, frequency));
        UUID jobId = job.getId();

        List<ImportedSeries> imported = new ArrayList<>();
        for (int v = 0; v < variables.size(); v++) {
            MeasurementSeries series = targets.get(v);
            int appended = appendObservations(series, rows, v, jobId);
            // flush() executes the batched INSERTs so the aggregation below sees them.
            observations.flush();

            refreshSeriesStatistics(series);
            imported.add(toImportedSeries(series));
            log.info("Imported {} new observations into series '{}' ({})", appended, series.getVariable(),
                    series.getId());
        }

        job.complete(dataset.getId(), timestamps.size() + table.skippedRowCount(), rows.size(),
                timestamps.size() - rows.size() + table.skippedRowCount(), imported.size());
        importJobs.save(job);

        SeriesResponse targetSeries = toResponse(seriesRepository
                .findByDatasetIdAndVariable(dataset.getId(), request.targetVariable()).orElseThrow());
        return new ImportResult(jobId, dataset.getId(), dataset.getName(), kind, json ? "JSON" : "CSV",
                request.targetVariable(), request.unit(), frequency.name(),
                timestamps.size() + table.skippedRowCount(), rows.size(),
                timestamps.size() - rows.size() + table.skippedRowCount(), targetSeries.startAt(),
                targetSeries.endAt(), imported,
                table.skippedRows().stream()
                        .limit(MeasurementValidator.MAX_REPORTED_VIOLATIONS)
                        .map(row -> new ImportResult.ImportViolation(row.line(), "value",
                                "Row skipped on request: at least one value is missing (no interpolation)"))
                        .toList());
    }

    private Dataset upsertDataset(ImportRequest request, DatasetKind kind) {
        String name = request.datasetName().trim();
        Dataset dataset = datasets.findByName(name).orElse(null);
        if (dataset == null) {
            return datasets.save(new Dataset(name, request.datasetDescription(), request.source()));
        }
        DatasetKind existingKind = seriesRepository.findAllDetailed().stream()
                .filter(s -> s.getDataset().getId().equals(dataset.getId()))
                .map(MeasurementSeries::getDatasetKind)
                .findFirst()
                .orElse(kind);
        if (existingKind != kind) {
            throw new BusinessRuleException("DATASET_KIND_CONFLICT",
                    "Dataset '" + name + "' is already registered as " + existingKind
                            + " and cannot receive " + kind + " data. Never mix physical meanings in one dataset.",
                    Map.of("datasetId", dataset.getId(), "existingKind", existingKind, "requestedKind", kind));
        }
        return dataset;
    }

    private int appendObservations(MeasurementSeries series, List<ParsedTable.Row> rows, int columnIndex,
                                   UUID jobId) {
        int appended = 0;
        int batch = 0;
        List<Observation> pending = new ArrayList<>(1000);
        for (ParsedTable.Row row : rows) {
            BigDecimal value = BigDecimal.valueOf(row.values()[columnIndex]).setScale(6, RoundingMode.HALF_UP);
            pending.add(new Observation(series, row.timestamp(), value, jobId));
            batch++;
            if (batch == 1000) {
                observations.saveAll(pending);
                appended += pending.size();
                pending.clear();
                batch = 0;
            }
        }
        if (!pending.isEmpty()) {
            observations.saveAll(pending);
            appended += pending.size();
        }
        return appended;
    }

    private void refreshSeriesStatistics(MeasurementSeries series) {
        ObservationAggregate agg = observations.aggregate(series.getId(), null, null);
        long count = agg == null ? 0 : agg.count();
        series.applyStatistics(count,
                agg == null ? null : agg.firstAt(),
                agg == null ? null : agg.lastAt(),
                agg == null ? null : agg.minValue(),
                agg == null ? null : agg.maxValue(),
                agg == null ? null : agg.avgValue(),
                agg == null ? null : agg.stddevValue(),
                series.getSkippedRows());
        seriesRepository.save(series);
    }

    // ------------------------------------------------------------------ queries

    @Transactional(readOnly = true)
    public PageResponse<SeriesResponse> listSeries(String search, String kind, String datasetName,
                                                   Boolean onlyTargets, int page, int size, String sort) {
        Pageable pageable = pageable(page, size, sort, "createdAt");
        Specification<MeasurementSeries> spec = Specification.unrestricted();
        spec = spec.and(SeriesSpecifications.matching(search));
        spec = spec.and(SeriesSpecifications.hasKind(parseNullableKind(kind)));
        spec = spec.and(SeriesSpecifications.inDataset(datasetName));
        spec = spec.and(SeriesSpecifications.onlyTargets(onlyTargets));
        Page<MeasurementSeries> result = seriesRepository.findAll(spec, pageable);
        return PageResponse.from(result, this::toResponse);
    }

    @Transactional(readOnly = true)
    public SeriesResponse getSeries(UUID id) {
        return toResponse(requireSeries(id));
    }

    @Transactional(readOnly = true)
    public List<DatasetResponse> listDatasets() {
        Map<UUID, DatasetResponse> byId = new LinkedHashMap<>();
        for (MeasurementSeries series : seriesRepository.findAllDetailed()) {
            Dataset dataset = series.getDataset();
            DatasetResponse current = byId.get(dataset.getId());
            List<SeriesResponse> list = new ArrayList<>(current == null ? List.of() : current.series());
            list.add(toResponse(series));
            byId.put(dataset.getId(), new DatasetResponse(dataset.getId(), dataset.getName(),
                    dataset.getDescription(), dataset.getSource(), list));
        }
        return new ArrayList<>(byId.values());
    }

    @Transactional(readOnly = true)
    public ObservationWindowResponse listObservations(UUID seriesId, Instant from, Instant to, int page, int size,
                                                      Integer context, String sort) {
        MeasurementSeries series = requireSeries(seriesId);
        Pageable pageable = pageable(page, size, sort, "observedAt");
        Page<Observation> result;
        if (from != null && to != null) {
            result = observations.findBySeriesIdAndObservedAtGreaterThanEqualAndObservedAtLessThanEqualOrderByObservedAtAsc(
                    seriesId, from, to, pageable);
        } else if (from != null) {
            result = observations.findBySeriesIdAndObservedAtGreaterThanEqualOrderByObservedAtAsc(
                    seriesId, from, pageable);
        } else if (to != null) {
            result = observations.findBySeriesIdAndObservedAtLessThanEqualOrderByObservedAtAsc(
                    seriesId, to, pageable);
        } else {
            result = observations.findBySeriesIdOrderByObservedAtAsc(seriesId, pageable);
        }

        List<String> featureOrder = featureOrderOf(series);
        List<Observation> pageRows = result.getContent();
        Map<Instant, Map<String, Double>> features = pageRows.isEmpty() ? Map.of()
                : featureValues(series.getDataset().getId(), featureOrder,
                pageRows.get(0).getObservedAt(), pageRows.get(pageRows.size() - 1).getObservedAt());
        List<MeasurementRow> rows = pageRows.stream()
                .map(observation -> toRow(featureOrder, observation, features))
                .toList();

        // `context` documents the feature window of the enclosing dataset so the
        // forecast-service knows exactly which variables the model expects.
        return new ObservationWindowResponse(result.getNumber(), result.getSize(), result.getTotalElements(),
                result.getTotalPages(), result.isFirst(), result.isLast(), series.getFrequency().name(),
                series.getUnit(), series.getEndAt(), featureOrder, rows);
    }

    /**
     * Lookup by observation id alone (the required {@code /api/observations/{id}}
     * contract): the owning series is derived from the row itself.
     */
    @Transactional(readOnly = true)
    public MeasurementRow observationById(Long observationId) {
        Observation observation = observations.findById(observationId)
                .orElseThrow(() -> new ResourceNotFoundException("Observation " + observationId + " does not exist"));
        MeasurementSeries series = requireSeries(observation.getSeries().getId());
        return toRow(series, observation);
    }

    /**
     * Observations in a time range ordered ascending, optionally limited to the
     * {@code limit} observations that end at {@code to} (descending selection).
     * Used to build a model input window.
     */
    @Transactional(readOnly = true)
    public ObservationWindowResponse window(UUID seriesId, Instant from, Instant before, int limit, String sort) {
        MeasurementSeries series = requireSeries(seriesId);
        int capped = Math.min(Math.max(limit, 1), 2048);
        org.springframework.data.domain.PageRequest latest = org.springframework.data.domain.PageRequest.of(0, capped);
        // The window always ends at the newest observation of the series (or at
        // `before`): the rows are selected newest first, then returned oldest
        // first, which is the order the models consume. Without `before`, a
        // plain ascending page would start at the beginning of the dataset.
        List<Observation> descending = before != null
                ? observations.findLastBefore(seriesId, before, latest)
                : observations.findLatest(seriesId, latest);
        List<String> featureOrder = featureOrderOf(series);
        List<Observation> ordered = descending.stream()
                .sorted(java.util.Comparator.comparing(Observation::getObservedAt))
                .toList();
        Map<Instant, Map<String, Double>> features = ordered.isEmpty() ? Map.of()
                : featureValues(series.getDataset().getId(), featureOrder,
                ordered.get(0).getObservedAt(), ordered.get(ordered.size() - 1).getObservedAt());
        List<MeasurementRow> rows = ordered.stream()
                .map(o -> toRow(featureOrder, o, features))
                .toList();
        return new ObservationWindowResponse(0, capped, rows.size(), 1, true, true,
                series.getFrequency().name(), series.getUnit(), series.getEndAt(), featureOrder, rows);
    }

    @Transactional(readOnly = true)
    public MeasurementRow getObservation(UUID seriesId, Long observationId) {
        MeasurementSeries series = requireSeries(seriesId);
        Observation observation = observations.findById(observationId)
                .orElseThrow(() -> new ResourceNotFoundException("Observation " + observationId + " does not exist"));
        if (!observation.getSeries().getId().equals(seriesId)) {
            throw new ResourceNotFoundException("Observation " + observationId + " does not belong to series " + seriesId);
        }
        return toRow(series, observation);
    }

    @Transactional(readOnly = true)
    public SeriesStatistics statistics(UUID seriesId, Instant from, Instant to, int latest) {
        MeasurementSeries series = requireSeries(seriesId);
        ObservationAggregate agg = observations.aggregate(seriesId, from, to);
        long count = agg == null ? 0 : agg.count();
        List<SeriesStatistics.SeriesPoint> latestPoints = List.of();
        Double median = null;
        Double p05 = null;
        Double p95 = null;
        if (count > 0 && count <= MAX_STATISTICS_POINTS) {
            Instant effectiveFrom = from != null ? from : agg.firstAt();
            Instant effectiveTo = to != null ? to : agg.lastAt();
            List<Observation> range = observations.findRange(seriesId, effectiveFrom, effectiveTo);
            double[] values = range.stream().mapToDouble(o -> o.getValue().doubleValue()).sorted().toArray();
            median = percentile(values, 0.5);
            p05 = percentile(values, 0.05);
            p95 = percentile(values, 0.95);
            int n = Math.min(Math.max(latest, 0), values.length);
            latestPoints = range.subList(range.size() - n, range.size()).stream()
                    .map(o -> new SeriesStatistics.SeriesPoint(o.getObservedAt(), o.getValue().doubleValue()))
                    .toList();
        }
        return new SeriesStatistics(series.getId(), series.getVariable(), series.getUnit(), from, to, count,
                agg == null ? null : agg.firstAt(), agg == null ? null : agg.lastAt(),
                agg == null ? null : agg.minValue(), agg == null ? null : agg.maxValue(),
                agg == null ? null : agg.avgValue(), agg == null ? null : agg.stddevValue(),
                median, p05, p95, latestPoints);
    }

    @Transactional(readOnly = true)
    public List<ObservationPoint> observationsInRange(UUID seriesId, Instant from, Instant to) {
        requireSeries(seriesId);
        return observations.findRange(seriesId, from, to).stream()
                .map(o -> new ObservationPoint(o.getObservedAt(), o.getValue().doubleValue()))
                .toList();
    }

    // ------------------------------------------------------------------ helpers

    public static double percentile(double[] sorted, double q) {
        if (sorted.length == 0) {
            return Double.NaN;
        }
        if (sorted.length == 1) {
            return sorted[0];
        }
        double position = q * (sorted.length - 1);
        int lower = (int) Math.floor(position);
        int upper = (int) Math.ceil(position);
        if (lower == upper) {
            return sorted[lower];
        }
        double fraction = position - lower;
        return sorted[lower] + fraction * (sorted[upper] - sorted[lower]);
    }

    private MeasurementSeries requireSeries(UUID id) {
        return seriesRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Measurement series " + id + " does not exist"));
    }

    /**
     * The dataset's variables with the target first: the order recorded in
     * {@code config/config.yaml} and the order the trained models consume.
     */
    public List<String> featureOrderOf(MeasurementSeries series) {
        List<String> order = seriesRepository.findByDatasetIdOrderByTargetDescVariableAsc(
                        series.getDataset().getId())
                .stream()
                .map(MeasurementSeries::getVariable)
                .collect(Collectors.toCollection(ArrayList::new));
        if (order.isEmpty()) {
            order.add(series.getVariable());
        }
        return order;
    }

    private MeasurementRow toRow(List<String> featureOrder, Observation observation,
                                 Map<Instant, Map<String, Double>> features) {
        // A dataset stores one series per variable: the model input of one
        // timestamp is the value of every variable of the dataset at that
        // instant. Filling every feature with the row's own value (the previous
        // behaviour) silently destroyed the multivariate signal.
        Map<String, Double> vector = features.get(observation.getObservedAt());
        Map<String, Double> rowFeatures = new LinkedHashMap<>();
        for (String feature : featureOrder) {
            rowFeatures.put(feature, vector == null ? null : vector.get(feature));
        }
        if (rowFeatures.get(observation.getSeries().getVariable()) == null) {
            // The observed variable is always known for its own row.
            rowFeatures.put(observation.getSeries().getVariable(), observation.getValue().doubleValue());
        }
        return new MeasurementRow(observation.getId(), observation.getObservedAt().toString(),
                observation.getValue().doubleValue(), rowFeatures);
    }

    /** Feature vector of a single observation (same contract as the window rows). */
    private MeasurementRow toRow(MeasurementSeries series, Observation observation) {
        List<String> featureOrder = featureOrderOf(series);
        Map<Instant, Map<String, Double>> features = featureValues(series.getDataset().getId(), featureOrder,
                observation.getObservedAt(), observation.getObservedAt());
        return toRow(featureOrder, observation, features);
    }

    /** Feature vectors of one dataset between two instants, keyed by timestamp. */
    private Map<Instant, Map<String, Double>> featureValues(UUID datasetId, List<String> featureOrder,
                                                            Instant from, Instant to) {
        Map<Instant, Map<String, Double>> byInstant = new HashMap<>();
        for (Object[] row : observations.findFeatureValues(datasetId, from, to)) {
            Instant instant = ObservationRepository.toInstant(row[1]);
            String variable = String.valueOf(row[2]);
            double value = ((Number) row[3]).doubleValue();
            byInstant.computeIfAbsent(instant, key -> {
                Map<String, Double> vector = new LinkedHashMap<>();
                for (String feature : featureOrder) {
                    vector.put(feature, null);
                }
                return vector;
            }).put(variable, value);
        }
        return byInstant;
    }

    private ImportedSeries toImportedSeries(MeasurementSeries series) {
        return new ImportedSeries(series.getId(), series.getVariable(), series.getUnit(), series.isTarget(),
                series.getObservationCount(), series.getStartAt(), series.getEndAt(), series.getValueMin(),
                series.getValueMax(), series.getValueMean(), series.getValueStddev());
    }

    public SeriesResponse toResponse(MeasurementSeries series) {
        Dataset dataset = series.getDataset();
        return new SeriesResponse(series.getId(), dataset.getId(), dataset.getName(), dataset.getDescription(),
                dataset.getSource(), series.getDatasetKind(), series.getDatasetKind().label(),
                series.getDatasetKind().isProxy(), series.getDatasetKind() == DatasetKind.WATER_CONSUMPTION,
                series.getVariable(), series.getUnit(), series.getFrequency().name(), series.isTarget(),
                series.getObservationCount(), series.getStartAt(), series.getEndAt(), series.getValueMin(),
                series.getValueMax(), series.getValueMean(), series.getValueStddev(), series.getSkippedRows(),
                series.getCreatedAt(), series.getUpdatedAt());
    }

    private static Frequency parseFrequency(String value) {
        String normalised = value.trim().toUpperCase(Locale.ROOT).replace(" ", "");
        normalised = switch (normalised) {
            case "HOURLY", "1H", "H", "PT1H" -> "PT1H";
            case "DAILY", "D", "1D", "P1D" -> "P1D";
            case "15MIN", "PT15M" -> "PT15M";
            case "30MIN", "PT30M" -> "PT30M";
            case "6H", "PT6H" -> "PT6H";
            default -> normalised;
        };
        try {
            return Frequency.valueOf(normalised);
        } catch (IllegalArgumentException ex) {
            throw violation("frequency", "must be one of " + Arrays.toString(Frequency.values())
                    + " (aliases: hourly, daily)");
        }
    }

    private static DatasetKind parseNullableKind(String kind) {
        return kind == null || kind.isBlank() ? null : DatasetKind.fromSlug(kind);
    }

    private static InvalidImportException violation(String field, String message) {
        return new InvalidImportException("Invalid import field '" + field + "'",
                Map.of("violations", List.of(new MeasurementValidator.ImportViolation(0, field, message))));
    }

    private static <T> T notNull(T value) {
        return value;
    }

    static Pageable pageable(int page, int size, String sort, String defaultProperty) {
        if (page < 0) {
            throw new InvalidQueryException("page must be >= 0");
        }
        if (size < 1 || size > com.aquasmart.common.api.PaginationLimits.MAX_PAGE_SIZE) {
            throw new InvalidQueryException("size must be between 1 and "
                    + com.aquasmart.common.api.PaginationLimits.MAX_PAGE_SIZE);
        }
        String[] parts = sort == null || sort.isBlank() ? new String[]{defaultProperty, "asc"} : sort.split(",");
        String property = parts[0].trim();
        boolean descending = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim());
        String field = switch (property) {
            case "observedAt", "value", "timestamp" -> "observedAt";
            case "createdAt", "updatedAt", "variable", "unit" -> property;
            case "observationCount", "startAt", "endAt", "valueMin", "valueMax", "valueMean" -> property;
            default -> defaultProperty;
        };
        return PageRequest.of(page, size, Sort.by(descending ? Sort.Direction.DESC : Sort.Direction.ASC, field));
    }
}
