package com.aquasmart.forecast.domain;

/**
 * Where the model input window came from.
 */
public enum InputSource {
    /** Last rows of the archived measurement series (the series' own history). */
    SERIES,
    /** Last rows of the reference snapshot bundled with ai-inference. */
    REFERENCE_SNAPSHOT,
    /** Reference snapshot extended with live upstream data (USGS NWIS). */
    REFERENCE_LIVE,
    /** Rows supplied explicitly in the request (pasted window). */
    EXPLICIT
}
