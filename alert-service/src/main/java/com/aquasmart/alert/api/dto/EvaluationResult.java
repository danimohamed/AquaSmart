package com.aquasmart.alert.api.dto;

import java.util.List;
import java.util.UUID;

/**
 * Outcome of one evaluation run.
 */
public record EvaluationResult(
        UUID seriesId,
        int rulesEvaluated,
        int pointsEvaluated,
        List<UUID> raised,
        List<UUID> updated,
        List<UUID> suppressed) {
}
