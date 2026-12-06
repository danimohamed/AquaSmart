package com.aquasmart.forecast.repository;

import com.aquasmart.forecast.domain.Prediction;
import com.aquasmart.forecast.domain.PredictionStatus;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.UUID;

/**
 * Filters of {@code GET /api/predictions}.
 */
public final class PredictionSpecifications {

    private PredictionSpecifications() {
    }

    public static Specification<Prediction> withStatus(PredictionStatus status) {
        return status == null ? null : (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    public static Specification<Prediction> withModel(String model) {
        if (model == null || model.isBlank()) {
            return null;
        }
        return (root, query, cb) -> cb.equal(cb.lower(root.get("modelName")), model.trim().toLowerCase());
    }

    public static Specification<Prediction> withDataset(String datasetKey) {
        if (datasetKey == null || datasetKey.isBlank()) {
            return null;
        }
        return (root, query, cb) -> cb.equal(root.get("datasetKey"), datasetKey.trim());
    }

    public static Specification<Prediction> forSeries(UUID seriesId) {
        return seriesId == null ? null : (root, query, cb) -> cb.equal(root.get("seriesId"), seriesId);
    }

    public static Specification<Prediction> createdAfter(Instant from) {
        return from == null ? null : (root, query, cb) -> cb.greaterThanOrEqualTo(root.get("createdAt"), from);
    }

    public static Specification<Prediction> createdBefore(Instant to) {
        return to == null ? null : (root, query, cb) -> cb.lessThanOrEqualTo(root.get("createdAt"), to);
    }

    static PredictionStatus parseNullable(String status) {
        return status == null || status.isBlank() ? null : PredictionStatus.valueOf(status.toUpperCase());
    }
}
