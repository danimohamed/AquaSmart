package com.aquasmart.alert.domain;

/**
 * Lifecycle of an alert:
 * <ul>
 *   <li>{@code ACTIVE} — the violation is current and unacknowledged;</li>
 *   <li>{@code ACKNOWLEDGED} — a user has taken note;</li>
 *   <li>{@code RESOLVED} — the measured value returned inside the thresholds.</li>
 * </ul>
 */
public enum AlertStatus {
    ACTIVE,
    ACKNOWLEDGED,
    RESOLVED
}
