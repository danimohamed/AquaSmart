package com.aquasmart.alert.service;

import com.aquasmart.alert.domain.AlertRule;
import com.aquasmart.alert.domain.Direction;
import com.aquasmart.alert.domain.Severity;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Pure threshold logic: decides, for an ordered list of values, which points
 * violate a rule and at which severity. Kept free of persistence so it can be
 * unit-tested exhaustively.
 *
 * <p>Rules:</p>
 * <ul>
 *   <li>a point <em>above</em> {@code upperWarning} is a violation; it is
 *       CRITICAL when {@code upperCritical} is configured and the point is at or
 *       above it, otherwise the rule's severity applies;</li>
 *   <li>symmetrically for {@code lowerWarning}/{@code lowerCritical};</li>
 *   <li>the first point of a run that satisfies the threshold is the event;</li>
 *   <li>when {@code sustainedPoints > 1}, a violation is only confirmed once
 *       that many consecutive points violate the same side, which removes
 *       single-sample spikes.</li>
 * </ul>
 */
public final class ThresholdEvaluator {

    private ThresholdEvaluator() {
    }

    /**
     * @param index     position of the confirming point in the evaluated list
     * @param value     observed value
     * @param boundary  the threshold reached (warning of the applicable severity)
     * @param direction side of the violation
     * @param severity  severity of the violation
     */
    public record Violation(int index, BigDecimal value, BigDecimal boundary, Direction direction,
                            Severity severity) {
    }

    /**
     * Evaluate the values of one rule.
     */
    public static List<Violation> evaluate(AlertRule rule, List<BigDecimal> values) {
        List<Violation> violations = new ArrayList<>();
        int sustain = Math.max(1, rule.getSustainedPoints());
        Direction runDirection = null;
        int runLength = 0;
        List<Violation> runViolations = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            BigDecimal value = values.get(i);
            Optional<Violation> violation = classify(rule, value, i);
            if (violation.isEmpty()) {
                runDirection = null;
                runLength = 0;
                runViolations.clear();
                continue;
            }
            Violation candidate = violation.get();
            if (candidate.direction() != runDirection) {
                runDirection = candidate.direction();
                runLength = 0;
                runViolations.clear();
            }
            runLength++;
            runViolations.add(candidate);
            if (runLength == sustain) {
                // The confirmations of one run form a single event; the most
                // severe finding of the run is what the alert reports.
                violations.add(candidate);
            } else if (runLength > sustain) {
                // Keep the strongest point of an ongoing run as the event value.
                Violation previous = runViolations.get(runViolations.size() - 2);
                if (candidate.severity().atLeast(previous.severity())
                        && violations.size() > 0) {
                    violations.set(violations.size() - 1, candidate);
                }
            }
        }
        return violations;
    }

    /**
     * Classify a single value against the rule's bounds.
     */
    public static Optional<Violation> classify(AlertRule rule, BigDecimal value, int index) {
        if (rule.getUpperCritical() != null && value.compareTo(rule.getUpperCritical()) >= 0) {
            return Optional.of(new Violation(index, value, rule.getUpperCritical(), Direction.ABOVE,
                    Severity.CRITICAL));
        }
        if (rule.getUpperWarning() != null && value.compareTo(rule.getUpperWarning()) > 0) {
            return Optional.of(new Violation(index, value, rule.getUpperWarning(), Direction.ABOVE,
                    rule.getSeverity()));
        }
        if (rule.getLowerCritical() != null && value.compareTo(rule.getLowerCritical()) <= 0) {
            return Optional.of(new Violation(index, value, rule.getLowerCritical(), Direction.BELOW,
                    Severity.CRITICAL));
        }
        if (rule.getLowerWarning() != null && value.compareTo(rule.getLowerWarning()) < 0) {
            return Optional.of(new Violation(index, value, rule.getLowerWarning(), Direction.BELOW,
                    rule.getSeverity()));
        }
        return Optional.empty();
    }
}
