package com.aquasmart.measurement.api.dto;

import com.aquasmart.common.api.DatasetKind;

import java.time.Instant;
import java.util.UUID;

/**
 * Read model of a measurement series, including everything a UI needs to show
 * its physical meaning without ambiguity.
 */
public record SeriesResponse(
        UUID id,
        UUID datasetId,
        String datasetName,
        String datasetDescription,
        String datasetSource,
        DatasetKind datasetKind,
        String datasetKindLabel,
        boolean proxy,
        boolean waterConsumption,
        String variable,
        String unit,
        String frequency,
        boolean target,
        long observationCount,
        Instant startAt,
        Instant endAt,
        Double valueMin,
        Double valueMax,
        Double valueMean,
        Double valueStddev,
        int skippedRows,
        Instant createdAt,
        Instant updatedAt) {
}
