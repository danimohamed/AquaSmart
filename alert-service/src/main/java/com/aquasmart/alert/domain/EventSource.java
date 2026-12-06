package com.aquasmart.alert.domain;

/**
 * Whether the evaluated points come from measured observations or from a
 * stored forecast. Kept explicit so that a measured threshold violation is
 * never confused with a predicted threshold warning.
 */
public enum EventSource {
    MEASUREMENT,
    FORECAST
}
