package com.aquasmart.measurement.api.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Import configuration sent alongside the uploaded file. The dataset name,
 * source, unit, frequency and target variable are explicit, and
 * {@code datasetKind} makes the physical meaning unmistakable.
 */
public record ImportRequest(
        String datasetName,
        String datasetDescription,
        String source,
        String datasetKind,
        String targetVariable,
        String unit,
        String frequency,
        Instant startTime,
        Instant endTime,
        Boolean allowDstGap,
        Boolean skipInvalidRows) {

    public ImportRequest {
        if (allowDstGap == null) {
            allowDstGap = Boolean.TRUE;
        }
        if (skipInvalidRows == null) {
            skipInvalidRows = Boolean.FALSE;
        }
    }
}
