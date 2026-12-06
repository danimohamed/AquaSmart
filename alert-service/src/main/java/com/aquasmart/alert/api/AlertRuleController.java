package com.aquasmart.alert.api;

import com.aquasmart.alert.api.dto.AlertRuleRequest;
import com.aquasmart.alert.api.dto.AlertRuleResponse;
import com.aquasmart.alert.service.AlertRuleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Threshold rule management.
 */
@RestController
@RequestMapping("/api/alerts/rules")
@Tag(name = "Alert rules", description = "Thresholds for measured values and forecasts")
public class AlertRuleController {

    private final AlertRuleService service;

    public AlertRuleController(AlertRuleService service) {
        this.service = service;
    }

    @PostMapping
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "Create a threshold rule",
            description = "Upper and lower bounds have independent warning and critical levels. "
                    + "metric=MEASUREMENT raises a real violation alert, metric=FORECAST a warning about a "
                    + "predicted value. A series can have one rule per metric.")
    public ResponseEntity<AlertRuleResponse> create(@RequestBody @Valid AlertRuleRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @GetMapping
    @Operation(summary = "List rules (optionally filtered by dataset kind)")
    public List<AlertRuleResponse> list(@RequestParam(required = false) String datasetKind) {
        return service.list(datasetKind);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Rule by identifier")
    public AlertRuleResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "Replace the thresholds and notification preferences of a rule")
    public AlertRuleResponse update(@PathVariable UUID id, @RequestBody @Valid AlertRuleRequest request) {
        return service.update(id, request);
    }

    @PatchMapping("/{id}/enabled")
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "Enable or disable a rule")
    public AlertRuleResponse setEnabled(@PathVariable UUID id, @RequestBody Map<String, Boolean> body) {
        return service.setEnabled(id, Boolean.TRUE.equals(body.get("enabled")));
    }
}
