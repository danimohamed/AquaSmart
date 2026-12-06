package com.aquasmart.measurement.api.dto;

/**
 * One row of an imported measurement series; {@code features} carries every
 * variable of the file in the dataset's canonical feature order.
 */
public record MeasurementRow(Long id, String timestamp, double value, java.util.Map<String, Double> features) {
}
