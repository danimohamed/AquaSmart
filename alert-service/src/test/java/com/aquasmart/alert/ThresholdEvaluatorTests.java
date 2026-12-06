package com.aquasmart.alert;

import com.aquasmart.alert.domain.AlertRule;
import com.aquasmart.alert.domain.Direction;
import com.aquasmart.alert.domain.EventSource;
import com.aquasmart.alert.domain.Metric;
import com.aquasmart.alert.domain.Severity;
import com.aquasmart.alert.service.ThresholdEvaluator;
import com.aquasmart.common.api.DatasetKind;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests of the threshold logic (no Spring context).
 */
class ThresholdEvaluatorTests {

    private static AlertRule rule(BigDecimal upperWarning, BigDecimal upperCritical,
                                  BigDecimal lowerWarning, BigDecimal lowerCritical, Severity severity,
                                  int sustained) {
        AlertRule rule = new AlertRule(UUID.randomUUID(), "series", DatasetKind.WATER_CONSUMPTION, Metric.MEASUREMENT,
                EventSource.MEASUREMENT, "m3", severity);
        rule.configure(upperWarning, upperCritical, lowerWarning, lowerCritical, severity, sustained, "m3",
                null, true, null, null, true, "series");
        return rule;
    }

    private static BigDecimal v(double value) {
        return BigDecimal.valueOf(value);
    }

    @Test
    void valueAboveWarningRaisesTheRuleSeverity() {
        AlertRule rule = rule(v(100), v(150), null, null, Severity.WARNING, 1);
        var violations = ThresholdEvaluator.evaluate(rule, List.of(v(50), v(120), v(99)));
        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).direction()).isEqualTo(Direction.ABOVE);
        assertThat(violations.get(0).severity()).isEqualTo(Severity.WARNING);
        assertThat(violations.get(0).value()).isEqualByComparingTo("120");
    }

    @Test
    void valueAtOrAboveCriticalIsCritical() {
        AlertRule rule = rule(v(100), v(150), null, null, Severity.WARNING, 1);
        var violations = ThresholdEvaluator.evaluate(rule, List.of(v(150)));
        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).severity()).isEqualTo(Severity.CRITICAL);
        assertThat(violations.get(0).boundary()).isEqualByComparingTo("150");
    }

    @Test
    void valueBelowLowerWarningRaisesBelowDirection() {
        AlertRule rule = rule(null, null, v(100), v(50), Severity.WARNING, 1);
        var violations = ThresholdEvaluator.evaluate(rule, List.of(v(80), v(51)));
        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).direction()).isEqualTo(Direction.BELOW);
    }

    @Test
    void valueAtOrBelowLowerCriticalIsCritical() {
        AlertRule rule = rule(null, null, v(100), v(50), Severity.WARNING, 1);
        var violations = ThresholdEvaluator.evaluate(rule, List.of(v(50)));
        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).severity()).isEqualTo(Severity.CRITICAL);
    }

    @Test
    void exactlyOnTheWarningBoundaryIsNotAViolation() {
        AlertRule rule = rule(v(100), null, v(10), null, Severity.WARNING, 1);
        assertThat(ThresholdEvaluator.evaluate(rule, List.of(v(100), v(10)))).isEmpty();
    }

    @Test
    void sustainedPointsSuppressSingleSpikes() {
        AlertRule rule = rule(v(100), null, null, null, Severity.WARNING, 3);
        List<BigDecimal> values = List.of(v(50), v(120), v(50), v(50), v(120), v(120), v(120));
        var violations = ThresholdEvaluator.evaluate(rule, values);
        assertThat(violations).hasSize(1);
        assertThat(violations.get(0).index()).isEqualTo(6);
    }

    @Test
    void durationIsTheDatasetKind() {
        AlertRule rule = rule(v(100), null, null, null, Severity.WARNING, 1);
        assertThat(rule.getDatasetKind()).isEqualTo(DatasetKind.WATER_CONSUMPTION);
    }
}
