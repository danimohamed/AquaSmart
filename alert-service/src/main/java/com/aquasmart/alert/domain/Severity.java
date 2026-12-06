package com.aquasmart.alert.domain;

/**
 * Severity of an alert or of a rule threshold.
 */
public enum Severity {
    INFO,
    WARNING,
    CRITICAL;

    public boolean atLeast(Severity other) {
        return ordinal() >= other.ordinal();
    }
}
