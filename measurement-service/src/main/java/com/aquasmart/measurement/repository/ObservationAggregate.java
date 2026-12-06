package com.aquasmart.measurement.repository;

import java.time.Instant;

/**
 * Result of one SQL aggregation over the observations of a series. Computed in
 * the database (a single native query) rather than by loading the rows.
 */
public interface ObservationAggregate {

    long count();

    Instant firstAt();

    Instant lastAt();

    Double minValue();

    Double maxValue();

    Double avgValue();

    Double stddevValue();

    ObservationAggregate EMPTY = new Row(0L, null, null, null, null, null, null);

    record Row(long count,
               Instant firstAt,
               Instant lastAt,
               Double minValue,
               Double maxValue,
               Double avgValue,
               Double stddevValue) implements ObservationAggregate {
    }
}
