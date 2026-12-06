package com.aquasmart.forecast.api;

import com.aquasmart.common.api.PageResponse;
import com.aquasmart.forecast.api.dto.ComparisonResponse;
import com.aquasmart.forecast.api.dto.PredictionRequest;
import com.aquasmart.forecast.api.dto.PredictionResponse;
import com.aquasmart.forecast.service.PredictionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * Forecasting REST API.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Predictions", description = "Run forecasts and browse the prediction archive")
public class PredictionController {

    private final PredictionService service;

    public PredictionController(PredictionService service) {
        this.service = service;
    }

    @PostMapping("/predictions")
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "Run a one-step forecast",
            description = "Validates the history window against the selected model (window length, frequency, "
                    + "units, feature order), calls ai-inference and archives the result. Reflects a 409 when "
                    + "the model/dataset/window combination is impossible and a 503 when the inference service "
                    + "is unreachable.")
    @ApiResponse(responseCode = "201", description = "Forecast archived")
    public ResponseEntity<PredictionResponse> create(@RequestBody @Valid PredictionRequest request,
                                                     Authentication authentication) {
        String user = authentication == null ? "anonymous" : authentication.getName();
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request, user));
    }

    @GetMapping("/predictions/{id}")
    @Operation(summary = "Prediction by identifier")
    public PredictionResponse byId(@PathVariable UUID id) {
        return service.get(id);
    }

    @GetMapping("/predictions")
    @Operation(summary = "Prediction history (paginated, filterable)")
    public PageResponse<PredictionResponse> list(
            @RequestParam(required = false) UUID seriesId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String model,
            @RequestParam(required = false) String dataset,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        return service.list(seriesId, status, model, dataset, from, to, page, size, sort);
    }

    @GetMapping("/series/{seriesId}/predictions")
    @Operation(summary = "Prediction history of one measurement series")
    public PageResponse<PredictionResponse> forSeries(
            @PathVariable UUID seriesId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        return service.listForSeries(seriesId, status, page, size, sort);
    }

    @GetMapping("/predictions/{id}/comparison")
    @Operation(summary = "Actual versus predicted values of a stored forecast",
            description = "Fetches the measured values at the forecast instants from measurement-service and "
                    + "computes MAE, RMSE and MAPE on the compared points. Points whose measurement is not yet "
                    + "available (or whose history came from the reference snapshot) are reported as missing.")
    public ComparisonResponse comparison(@PathVariable UUID id) {
        return service.compare(id);
    }
}
