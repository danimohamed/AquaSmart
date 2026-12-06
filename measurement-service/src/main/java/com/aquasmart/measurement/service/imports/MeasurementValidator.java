package com.aquasmart.measurement.service.imports;

import com.aquasmart.common.error.InvalidImportException;
import com.aquasmart.measurement.domain.Frequency;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Validates one variable of an uploaded file: the name (CSV column / JSON key),
 * the declared unit and the time grid.
 *
 * <p>The time grid is checked against the declared {@link Frequency}. When
 * {@code allowDstGap} is enabled (default) a single missing step shortly before
 * the spring-forward transition and a one-step overlap shortly before the
 * autumn fall-back are accepted, because those hours do not exist / exist twice
 * in the local wall clock. This mirrors the KIT preprocessing decision recorded
 * in {@code docs/FINAL_AUDIT.md}: the 6 spring-forward hours are genuinely
 * absent, so refusing them would reject the official file.</p>
 */
public final class MeasurementValidator {

    public static final int MAX_REPORTED_VIOLATIONS = 25;
    private static final Set<Integer> DST_MONTHS = Set.of(3, 10);

    private MeasurementValidator() {
    }

    public static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidImportException("Missing required import field", java.util.Map.of(
                    "violations", List.of(new ImportViolation(0, field, "must not be blank"))));
        }
    }

    /**
     * Result of the time-grid validation.
     *
     * @param toleranceMinutes the accepted absolute deviation from the declared step
     * @param gaps             timestamps that were accepted as DST gaps
     */
    public record GridCheck(int toleranceMinutes, List<String> gaps) {
    }

    public record ImportViolation(int line, String field, String message) {
    }

    /**
     * Validate that {@code timestamps} (sorted, one per file row) follow the
     * declared frequency. Returns the accepted DST gaps for the import report.
     */
    public static GridCheck validateGrid(List<java.time.Instant> timestamps, Frequency frequency,
                                         boolean allowDstGap) {
        Duration step = Duration.ofMinutes(frequency.minutes());
        long expected = step.toSeconds();
        long tolerance = frequency == Frequency.P1D ? 0 : Math.max(1, expected / 60);
        List<ImportViolation> violations = new ArrayList<>();
        List<String> acceptedGaps = new ArrayList<>();

        for (int i = 1; i < timestamps.size(); i++) {
            java.time.Instant previous = timestamps.get(i - 1);
            java.time.Instant current = timestamps.get(i);
            long delta = Duration.between(previous, current).toSeconds();
            if (delta == expected || Math.abs(delta - expected) <= tolerance) {
                continue;
            }
            boolean springGap = allowDstGap && isSpringGap(previous, current, expected);
            boolean autumnOverlap = allowDstGap && delta > 0 && delta < expected
                    && isAutumnHour(previous, current) && (expected - delta) <= 3600;
            if (springGap || autumnOverlap) {
                acceptedGaps.add(previous + " -> " + current);
                continue;
            }
            if (violations.size() < MAX_REPORTED_VIOLATIONS) {
                violations.add(new ImportViolation(i + 2, "timestamp",
                        "Expected a step of " + frequency + " (" + expected + " s) but found "
                                + delta + " s between " + previous + " and " + current));
            }
        }
        if (!violations.isEmpty()) {
            throw new InvalidImportException(
                    violations.size() + " timestamp(s) do not follow the declared frequency " + frequency
                            + (allowDstGap ? "" : " (DST gaps are not allowed for this import)"),
                    java.util.Map.of("violations", violations));
        }
        return new GridCheck((int) tolerance, acceptedGaps);
    }

    /**
     * Spring-forward: the hour 02:00-03:00 does not exist on the transition day,
     * so consecutive local timestamps around it differ by two steps.
     */
    static boolean isSpringGap(java.time.Instant previous, java.time.Instant current, long expectedSeconds) {
        long delta = Duration.between(previous, current).toSeconds();
        if (delta != expectedSeconds + 3600) {
            return false;
        }
        java.time.LocalDateTime local = java.time.LocalDateTime.ofInstant(previous, java.time.ZoneOffset.UTC);
        return isDstWindow(local);
    }

    static boolean isAutumnHour(java.time.Instant previous, java.time.Instant current) {
        java.time.LocalDateTime local = java.time.LocalDateTime.ofInstant(current, java.time.ZoneOffset.UTC);
        return isDstWindow(local);
    }

    private static boolean isDstWindow(java.time.LocalDateTime local) {
        int hour = local.getHour();
        return DST_MONTHS.contains(local.getMonthValue()) && hour >= 1 && hour <= 3;
    }
}
