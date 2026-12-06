package com.aquasmart.measurement.api.dto;

import java.time.Instant;

/**
 * A measurement aligned with a forecast instant, used by the actual-vs-predicted
 * comparison endpoint.
 */
public record ObservationPoint(Instant observedAt, double value) {
}
