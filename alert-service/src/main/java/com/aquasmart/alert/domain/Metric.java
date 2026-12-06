package com.aquasmart.alert.domain;

/**
 * The quantity a rule watches.
 */
public enum Metric {
    /** The measured value of the series (a real violation). */
    MEASUREMENT,
    /** The value predicted by a model (a warning about the future). */
    FORECAST
}
