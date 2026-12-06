package com.aquasmart.alert;

import com.aquasmart.alert.domain.AlertRule;
import com.aquasmart.alert.domain.DedupPolicy;
import com.aquasmart.alert.domain.Direction;
import com.aquasmart.alert.domain.EventSource;
import com.aquasmart.alert.domain.Metric;
import com.aquasmart.alert.domain.Severity;
import com.aquasmart.common.api.DatasetKind;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Deduplication keys must be stable inside one period and differ across periods
 * and sides.
 */
class DedupPolicyTests {

    private static AlertRule rule(Metric metric, Integer interval) {
        AlertRule rule = new AlertRule(UUID.randomUUID(), "s", DatasetKind.WATER_CONSUMPTION, metric,
                metric == Metric.FORECAST ? EventSource.FORECAST : EventSource.MEASUREMENT, "m3", Severity.WARNING);
        rule.configure(BigDecimal.ONE, null, null, null, Severity.WARNING, 1, "m3", interval, true, null, null,
                true, "s");
        return rule;
    }

    @Test
    void samePeriodSameDirectionGivesTheSameKey() {
        AlertRule rule = rule(Metric.MEASUREMENT, null);
        UUID series = UUID.randomUUID();
        String first = DedupPolicy.dedupKey(rule, series, Direction.ABOVE, Instant.parse("2026-12-03T10:05:00Z"));
        String second = DedupPolicy.dedupKey(rule, series, Direction.ABOVE, Instant.parse("2026-12-03T10:55:00Z"));
        assertThat(first).isEqualTo(second);
    }

    @Test
    void nextPeriodStartsANewEvent() {
        AlertRule rule = rule(Metric.MEASUREMENT, null);
        UUID series = UUID.randomUUID();
        assertThat(DedupPolicy.dedupKey(rule, series, Direction.ABOVE, Instant.parse("2026-12-03T10:00:00Z")))
                .isNotEqualTo(DedupPolicy.dedupKey(rule, series, Direction.ABOVE, Instant.parse("2026-12-03T11:00:00Z")));
    }

    @Test
    void sidesAndSeriesAreDistinct() {
        AlertRule rule = rule(Metric.MEASUREMENT, null);
        UUID series = UUID.randomUUID();
        Instant at = Instant.parse("2026-12-03T10:00:00Z");
        assertThat(DedupPolicy.dedupKey(rule, series, Direction.ABOVE, at))
                .isNotEqualTo(DedupPolicy.dedupKey(rule, series, Direction.BELOW, at));
        assertThat(DedupPolicy.dedupKey(rule, series, Direction.ABOVE, at))
                .isNotEqualTo(DedupPolicy.dedupKey(rule, UUID.randomUUID(), Direction.ABOVE, at));
    }

    @Test
    void forecastEventsUseDailyBucketsUnlessConfigured() {
        AlertRule rule = rule(Metric.FORECAST, null);
        UUID series = UUID.randomUUID();
        assertThat(DedupPolicy.dedupKey(rule, series, Direction.ABOVE, Instant.parse("2026-12-03T01:00:00Z")))
                .isEqualTo(DedupPolicy.dedupKey(rule, series, Direction.ABOVE, Instant.parse("2026-12-03T22:00:00Z")));
        AlertRule custom = rule(Metric.FORECAST, 15);
        assertThat(DedupPolicy.bucketSeconds(custom)).isEqualTo(900);
    }
}
