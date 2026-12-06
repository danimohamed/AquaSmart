package com.aquasmart.measurement.api.dto;

import com.aquasmart.common.api.DatasetKind;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Result of one import: what was accepted, what was skipped, and why.
 */
public record ImportResult(
        UUID importJobId,
        UUID datasetId,
        String datasetName,
        DatasetKind datasetKind,
        String format,
        String targetVariable,
        String unit,
        String frequency,
        int totalRows,
        int insertedRows,
        int skippedRows,
        Instant startAt,
        Instant endAt,
        List<ImportedSeries> series,
        List<ImportViolation> skipped) {

    public record ImportViolation(int line, String field, String message) {
    }
}
