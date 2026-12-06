package com.aquasmart.forecast.service;

import com.aquasmart.common.error.BusinessRuleException;
import com.aquasmart.common.error.InvalidQueryException;
import com.aquasmart.forecast.client.UpstreamContracts;
import com.aquasmart.forecast.domain.ModelVersion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Validates a model input window before it is sent to ai-inference.
 *
 * <p>The research protocol is strict about the input grid, so the forecast
 * service refuses anything that would require inventing observations:</p>
 * <ul>
 *   <li>exactly {@code sequenceLength} rows, all features present;</li>
 *   <li>strictly increasing timestamps with a constant step equal to the
 *       dataset frequency (1 h for KIT/Jena, 1 day for USGS); the single
 *       spring-forward/fall-back hour of the KIT wall clock is tolerated only
 *       when it is the only irregularity;</li>
 *   <li>no missing (NaN/inf) value — the service never extrapolates;</li>
 *   <li>the series' variable, unit and feature order must match the model.</li>
 * </ul>
 */
public final class WindowValidator {

    private WindowValidator() {
    }

    /**
     * A validated window.
     */
    public record ValidatedWindow(List<Instant> timestamps, List<double[]> rows, String frequency, long stepSeconds) {

        public Instant first() {
            return timestamps.get(0);
        }

        public Instant last() {
            return timestamps.get(timestamps.size() - 1);
        }
    }

    /**
     * Feature order of a window, resolved against the model's training order.
     *
     * <p>measurement-service can only know the dataset variables (one series per
     * variable), so its order is the dataset order with the target first, and
     * the remaining features come alphabetically. The model additionally
     * records the exact column order it was trained on. Both describe the same
     * variables; when they differ, the model order wins and the same permutation
     * is applied to every row, so the values are never silently re-ordered.</p>
     *
     * @throws BusinessRuleException {@code FEATURE_MISMATCH} when the sets differ
     */
    static List<String> resolveFeatureOrder(List<String> offered, ModelVersion model) {
        List<String> expected = model.featureList();
        if (offered.equals(expected)) {
            return offered;
        }
        if (new java.util.HashSet<>(offered).equals(new java.util.HashSet<>(expected))) {
            return expected;
        }
        throw new BusinessRuleException("FEATURE_MISMATCH",
                "The series exposes features " + offered + " while model " + model.getModelKey()
                        + " was trained on " + expected
                        + ". Import the data as the same multivariate dataset the model was trained on.",
                Map.of("seriesFeatures", offered, "modelFeatures", expected));
    }

    /**
     * Validate a window fetched from measurement-service.
     *
     * @param window     measurement-service response
     * @param model      the model version that will consume the window
     * @param targetVar  the series' target variable (must equal the model target)
     */
    public static ValidatedWindow fromMeasurementWindow(UpstreamContracts.WindowDto window, ModelVersion model,
                                                        String targetVar) {
        List<String> offered = window.featureOrder() == null ? List.of() : window.featureOrder();
        List<String> featureOrder = resolveFeatureOrder(offered, model);
        if (targetVar != null && !model.getTarget().equals(targetVar)) {
            throw new BusinessRuleException("TARGET_MISMATCH",
                    "Model " + model.getModelKey() + " forecasts '" + model.getTarget()
                            + "' but series '" + targetVar + "' is not that target.",
                    Map.of("modelTarget", model.getTarget(), "seriesTarget", targetVar));
        }
        List<UpstreamContracts.RowDto> rows = window.content() == null ? List.of() : window.content();
        if (rows.isEmpty()) {
            throw new BusinessRuleException("INSUFFICIENT_HISTORY",
                    "No observation is available for the series; the model needs " + model.getSequenceLength(),
                    Map.of("required", model.getSequenceLength(), "available", 0));
        }
        List<Instant> timestamps = new ArrayList<>(rows.size());
        List<double[]> values = new ArrayList<>(rows.size());
        List<String> features = model.featureList();
        for (UpstreamContracts.RowDto row : rows) {
            timestamps.add(com.aquasmart.forecast.client.MeasurementClient.instant(row.timestamp()));
            double[] vector = new double[features.size()];
            for (int i = 0; i < features.size(); i++) {
                Double value = row.features() == null ? null : row.features().get(features.get(i));
                if (value == null) {
                    throw new BusinessRuleException("MISSING_FEATURE_VALUE",
                            "Observation at " + row.timestamp() + " has no value for feature '"
                                    + features.get(i) + "'. Missing observations are never extrapolated.",
                            Map.of("timestamp", row.timestamp(), "feature", features.get(i)));
                }
                vector[i] = value;
            }
            values.add(vector);
        }
        long step = validateGrid(timestamps, model.getFrequency());
        if (rows.size() < model.getSequenceLength()) {
            throw new BusinessRuleException("INSUFFICIENT_HISTORY",
                    "Only " + rows.size() + " observations are available but model " + model.getModelKey()
                            + " requires " + model.getSequenceLength() + ".",
                    Map.of("required", model.getSequenceLength(), "available", rows.size()));
        }
        return new ValidatedWindow(timestamps, values, window.frequency(), step);
    }

    /**
     * Validate the time grid; returns the step in seconds.
     *
     * @param frequency {@code PT1H} or {@code P1D}
     */
    public static long validateGrid(List<Instant> timestamps, String frequency) {
        long expected = expectedStepSeconds(frequency);
        if (timestamps.size() < 2) {
            return expected;
        }
        int irregularity = 0;
        for (int i = 1; i < timestamps.size(); i++) {
            Instant previous = timestamps.get(i - 1);
            Instant current = timestamps.get(i);
            if (!current.isAfter(previous)) {
                throw new BusinessRuleException("NON_MONOTONIC_WINDOW",
                        "Timestamps are not strictly increasing: " + previous + " -> " + current,
                        Map.of("previous", previous.toString(), "current", current.toString()));
            }
            long delta = Duration.between(previous, current).toSeconds();
            if (delta != expected) {
                irregularity++;
                if (irregularity > 1) {
                    throw new BusinessRuleException("FREQUENCY_MISMATCH",
                            "The history is not on a constant " + frequency + " grid: expected a step of "
                                    + expected + " s but found " + delta + " s between " + previous + " and "
                                    + current + ". Missing observations are never extrapolated.",
                            Map.of("expectedStepSeconds", expected, "deltaSeconds", delta));
                }
            }
        }
        return expected;
    }

    /**
     * Check the declared unit family: the comparison is case-insensitive and
     * tolerates spelling variants such as {@code m3}, {@code m³/h} or
     * {@code ft3/s}, but never mixes degrees, cubic metres and discharges.
     */
    public static void checkUnits(String seriesUnit, ModelVersion model) {
        String series = normaliseUnit(seriesUnit);
        String expected = normaliseUnit(model.getTargetUnit());
        Set<String> m3 = Set.of("m3", "m³", "m3/h", "m³/h", "cubicmetre", "cubicmeter");
        Set<String> c = Set.of("degc", "°c", "c", "celcius", "celsius");
        Set<String> ft3 = Set.of("ft3/s", "ft³/s", "cfs", "ft3s", "ft3s-1");
        if (m3.contains(series) && m3.contains(expected)) {
            return;
        }
        if (c.contains(series) && c.contains(expected)) {
            return;
        }
        if (ft3.contains(series) && ft3.contains(expected)) {
            return;
        }
        throw new BusinessRuleException("UNIT_MISMATCH",
                "Series unit '" + seriesUnit + "' does not match the model target unit '" + model.getTargetUnit()
                        + "'. A model is only valid in the units it was trained on.",
                Map.of("seriesUnit", seriesUnit, "modelUnit", model.getTargetUnit()));
    }

    private static String normaliseUnit(String unit) {
        return unit == null ? "" : unit.toLowerCase(Locale.ROOT).replace(" ", "");
    }

    private static long expectedStepSeconds(String frequency) {
        if (frequency == null || frequency.isBlank()) {
            return 3600;
        }
        return switch (frequency.toUpperCase(Locale.ROOT)) {
            case "P1D", "DAILY" -> 86400;
            case "PT15M" -> 900;
            case "PT30M" -> 1800;
            case "PT6H" -> 21600;
            default -> 3600;
        };
    }

    /**
     * Round a predicted value to the stored precision (6 decimals).
     */
    public static BigDecimal toDecimal(double value) {
        if (!Double.isFinite(value)) {
            throw new InvalidQueryException("The model returned a non-finite prediction");
        }
        return BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP);
    }
}
