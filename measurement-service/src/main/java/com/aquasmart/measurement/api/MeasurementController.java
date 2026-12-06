package com.aquasmart.measurement.api;

import com.aquasmart.common.api.PageResponse;
import com.aquasmart.measurement.api.dto.DatasetResponse;
import com.aquasmart.measurement.api.dto.ImportRequest;
import com.aquasmart.measurement.api.dto.ImportResult;
import com.aquasmart.measurement.api.dto.MeasurementRow;
import com.aquasmart.measurement.api.dto.ObservationPoint;
import com.aquasmart.measurement.api.dto.ObservationWindowResponse;
import com.aquasmart.measurement.api.dto.SeriesResponse;
import com.aquasmart.measurement.api.dto.SeriesStatistics;
import com.aquasmart.measurement.service.MeasurementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Measurement REST API (measurement schema owner).
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Measurements", description = "Import, discover and query measurement series")
public class MeasurementController {

    private final MeasurementService service;

    public MeasurementController(MeasurementService service) {
        this.service = service;
    }

    @PostMapping(value = "/data/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "Import a CSV or JSON measurement file",
            description = "Validates columns, timestamps, frequency, units and missing values before writing "
                    + "anything. Invalid files are rejected with a per-line violation list (HTTP 422).")
    @ApiResponse(responseCode = "201", description = "Imported")
    @ApiResponse(responseCode = "422", description = "Invalid file", content = @Content(schema = @Schema(implementation = com.aquasmart.common.error.ApiError.class)))
    public ResponseEntity<ImportResult> importFile(
            @Parameter(description = "CSV or JSON file (UTF-8)", required = true)
            @RequestPart("file") MultipartFile file,
            @Parameter(description = "Dataset name, e.g. 'USGS Potomac 01646500'", required = true)
            @RequestParam @NotBlank @Size(max = 120) String datasetName,
            @Parameter(description = "Physical meaning", required = true,
                    schema = @Schema(allowableValues = {"WATER_CONSUMPTION", "RIVER_DISCHARGE", "METEOROLOGICAL_PROXY"}))
            @RequestParam @NotBlank @Pattern(regexp = "WATER_CONSUMPTION|RIVER_DISCHARGE|METEOROLOGICAL_PROXY") String datasetKind,
            @Parameter(description = "Column that the forecasting models predict", required = true)
            @RequestParam @NotBlank String targetVariable,
            @Parameter(description = "Physical unit of every variable, e.g. m3, ft3/s, degC", required = true)
            @RequestParam @NotBlank @Size(max = 40) String unit,
            @Parameter(description = "Sampling frequency", required = true,
                    schema = @Schema(allowableValues = {"PT15M", "PT30M", "PT1H", "PT6H", "P1D"}))
            @RequestParam @NotBlank String frequency,
            @Parameter(description = "Free-text source (URL, DOI, provider)") @RequestParam(required = false) String source,
            @Parameter(description = "Dataset description") @RequestParam(required = false) String datasetDescription,
            @Parameter(description = "Keep only observations at or after this instant (ISO-8601)")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startTime,
            @Parameter(description = "Keep only observations at or before this instant (ISO-8601)")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endTime,
            @Parameter(description = "Accept the spring-forward/fall-back hours of a DST calendar (default true)")
            @RequestParam(required = false) Boolean allowDstGap,
            @Parameter(description = "Count rows with empty values as skipped instead of rejecting the file; gaps are reported, never interpolated")
            @RequestParam(required = false) Boolean skipInvalidRows) throws IOException {
        ImportResult result = service.importData(file, new ImportRequest(datasetName, datasetDescription, source,
                datasetKind, targetVariable, unit, frequency, startTime, endTime, allowDstGap,
                skipInvalidRows));
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @PostMapping(value = "/data/import/json", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "Import measurements from a JSON request body",
            description = "Same validation contract as the multipart endpoint; useful for scripts and CI.")
    public ResponseEntity<ImportResult> importJson(@RequestBody JsonImportBody body) {
        ImportResult result = service.importJson(body.request(), body.fileName(), body.content());
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @GetMapping("/datasets")
    @Operation(summary = "List datasets with their series")
    public List<DatasetResponse> datasets() {
        return service.listDatasets();
    }

    @GetMapping("/series")
    @Operation(summary = "Search measurement series (paginated)")
    public PageResponse<SeriesResponse> series(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String kind,
            @RequestParam(required = false) String dataset,
            @RequestParam(required = false) Boolean onlyTargets,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String sort) {
        return service.listSeries(search, kind, dataset, onlyTargets, page, size, sort);
    }

    @GetMapping("/series/{id}")
    @Operation(summary = "Series metadata (physical meaning, unit, frequency, coverage)")
    public SeriesResponse seriesById(@PathVariable UUID id) {
        return service.getSeries(id);
    }

    @GetMapping("/series/{id}/observations")
    @Operation(summary = "Observations of a series (paginated, optional time range)")
    public ObservationWindowResponse observations(
            @PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String sort) {
        return service.listObservations(id, from, to, page, size, null, sort);
    }

    @GetMapping("/series/{id}/window")
    @Operation(summary = "Feature-ordered window used by the forecast-service",
            description = "Returns the observations and the dataset feature order; the forecast-service builds "
                    + "the model input with this exact order.")
    public ObservationWindowResponse window(
            @PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @Parameter(description = "Observations strictly before this instant are returned (newest last)")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant before,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant beforeTimestamp,
            @RequestParam(defaultValue = "48") int size,
            @RequestParam(required = false) String sort,
            @Parameter(description = "Inclusive on the left and exclusive on the right; only values 5, 25, 50 "
                    + "(percentiles) are meaningful and are ignored by this window endpoint.")
            @RequestParam(defaultValue = "50") int correct) {
        return service.window(id, from, before != null ? before : beforeTimestamp, size, sort);
    }

    @GetMapping("/series/{id}/observations/{observationId}")
    @Operation(summary = "Single observation of a series")
    public MeasurementRow observation(@PathVariable UUID id, @PathVariable Long observationId) {
        return service.getObservation(id, observationId);
    }

    @GetMapping("/series/{id}/statistics")
    @Operation(summary = "Statistics of a series over an optional range")
    public SeriesStatistics statistics(
            @PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "12") int latest) {
        return service.statistics(id, from, to, latest);
    }

    @GetMapping("/series/{id}/range")
    @Operation(summary = "All observations inside a time range (used by forecast comparison)")
    public List<ObservationPoint> range(
            @PathVariable UUID id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return service.observationsInRange(id, from, to);
    }

    @GetMapping("/observations/{id}")
    @Operation(summary = "Single observation by identifier (series resolved from the row)",
            description = "Kept for the required /api/observations/{id} contract; use "
                    + "/api/series/{seriesId}/observations/{observationId} when the series is known.")
    public MeasurementRow observationById(@PathVariable Long id) {
        return service.observationById(id);
    }

    /**
     * JSON import body. {@code content} is the measurement document itself
     * (<code>{"rows":[...]}</code> or <code>{"variables":[...],"data":[...]}</code>),
     * either as a JSON string or as a nested JSON object.
     */
    public record JsonImportBody(ImportRequest request, String fileName, Object content) {
    }
}
