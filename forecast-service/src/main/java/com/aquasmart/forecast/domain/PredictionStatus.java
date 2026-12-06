package com.aquasmart.forecast.domain;

/**
 * Lifecycle of a prediction row:
 * <ul>
 *   <li>{@code PENDING} — accepted, inference in flight (or in flight failed);</li>
 *   <li>{@code COMPLETED} — values stored and usable by the comparison and alert flows;</li>
 *   <li>{@code FAILED} — the inference service rejected the request or was unavailable.</li>
 * </ul>
 */
public enum PredictionStatus {
    PENDING,
    COMPLETED,
    FAILED
}
