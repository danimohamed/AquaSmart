package com.aquasmart.forecast.api;

import com.aquasmart.forecast.client.InferenceClient;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Read-only passthrough of the ai-inference reference timelines.
 *
 * <p>The dashboard must be able to show which researched snapshot a
 * REFERENCE_SNAPSHOT/LIVE forecast would start from without knowing the AI
 * service address (it is not reachable from the browser), so this contract is
 * exposed on the same origin as the rest of the forecast API.</p>
 */
@RestController
@RequestMapping("/api/reference")
@Tag(name = "Reference data", description = "Researched reference timelines served by ai-inference")
public class ReferenceController {

    private final InferenceClient inference;

    public ReferenceController(InferenceClient inference) {
        this.inference = inference;
    }

    @GetMapping("/{dataset}")
    @Operation(summary = "Reference timeline of a dataset",
            description = "Coverage, frequency and live-access policy of the snapshot used for "
                    + "reference forecasts (jena, usgs or instructor).")
    public Map<String, Object> reference(@PathVariable String dataset) {
        return inference.reference(dataset);
    }
}
