package com.aquasmart.alert.domain;

/**
 * Deduplication policy for alerts.
 *
 * <p>An alert identifies one <em>event</em>, not one evaluation: the same
 * series, the same metric, the same direction, inside the same time bucket.
 * The bucket is derived from the rule's evaluation cadence, so continuous
 * violations of a long-running condition do not create an alert per sample,
 * while a violation that recurs in a later period is a new event.</p>
 *
 * <p>Additionally, an acknowledged alert suppresses new alerts for the same
 * event for {@code suppressAfterAckHours} hours (configurable; 0 disables it).</p>
 */
public final class DedupPolicy {

    private DedupPolicy() {
    }

    /**
     * Bucket width in seconds: the rule's evaluation cadence when configured,
     * otherwise a default per metric (forecasts are event-specific, measured
     * violations are bucketed per hour).
     */
    public static long bucketSeconds(AlertRule rule) {
        if (rule.getEvaluationIntervalMinutes() != null && rule.getEvaluationIntervalMinutes() > 0) {
            return rule.getEvaluationIntervalMinutes() * 60L;
        }
        return rule.getMetric() == Metric.FORECAST ? 24 * 3600L : 3600L;
    }

    /**
     * The deduplication key of the event to which {@code eventAt} belongs.
     */
    public static String dedupKey(AlertRule rule, java.util.UUID seriesId, Direction direction,
                                  java.time.Instant eventAt) {
        long bucket = bucketSeconds(rule);
        long epochBucket = Math.floorDiv(eventAt.getEpochSecond(), bucket);
        return seriesId + "|" + rule.getMetric() + "|" + direction + "|" + epochBucket;
    }
}
