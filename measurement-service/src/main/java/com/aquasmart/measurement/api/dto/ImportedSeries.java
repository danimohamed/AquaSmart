package com.aquasmart.measurement.api.dto;

import com.aquasmart.common.api.DatasetKind;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One imported variable of a batch.
 */
public record ImportedSeries(
        UUID id,
        String variable,
        String unit,
        boolean target,
        long observationCount,
        Instant startAt,
        Instant endAt,
        Double valueMin,
        Double valueMax,
        Double valueMean,
        Double valueStddev) {
}
