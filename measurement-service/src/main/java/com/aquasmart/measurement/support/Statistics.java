package com.aquasmart.measurement.support;

/**
 * Percentile helpers shared by the statistics endpoint and tested directly.
 */
public final class Statistics {

    private Statistics() {
    }

    /**
     * Linear-interpolation percentile (the same definition as PostgreSQL's
     * {@code percentile_cont}), applied to an ascending-sorted array.
     */
    public static double percentile(double[] sortedAscending, double quantile) {
        if (sortedAscending.length == 0) {
            return Double.NaN;
        }
        if (sortedAscending.length == 1) {
            return sortedAscending[0];
        }
        double position = quantile * (sortedAscending.length - 1);
        int lower = (int) Math.floor(position);
        int upper = (int) Math.ceil(position);
        if (lower == upper) {
            return sortedAscending[lower];
        }
        return sortedAscending[lower] + (position - lower) * (sortedAscending[upper] - sortedAscending[lower]);
    }
}
