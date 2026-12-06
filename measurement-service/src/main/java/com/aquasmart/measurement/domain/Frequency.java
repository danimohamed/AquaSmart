package com.aquasmart.measurement.domain;

/**
 * How the rows of a series are spaced in time. The importer verifies the actual
 * timestamps against the declared frequency (daylight-saving gaps are accepted
 * only when explicitly declared through {@code allowDstGap}).
 */
public enum Frequency {
    PT15M(15),
    PT30M(30),
    PT1H(60),
    PT6H(360),
    P1D(1440);

    private final long minutes;

    Frequency(long minutes) {
        this.minutes = minutes;
    }

    public long minutes() {
        return minutes;
    }
}
