package com.aquasmart.measurement.repository;

import com.aquasmart.common.api.DatasetKind;
import com.aquasmart.measurement.domain.Dataset;
import com.aquasmart.measurement.domain.MeasurementSeries;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import org.springframework.data.jpa.domain.Specification;

import java.util.Locale;

/**
 * Declarative filters used by {@code GET /api/series} (search, dataset kind,
 * dataset name, target flag). A {@code null} result means "no restriction".
 */
public final class SeriesSpecifications {

    private SeriesSpecifications() {
    }

    public static Specification<MeasurementSeries> matching(String term) {
        if (term == null || term.isBlank()) {
            return null;
        }
        String like = "%" + term.trim().toLowerCase(Locale.ROOT) + "%";
        return (root, query, cb) -> {
            Join<MeasurementSeries, Dataset> dataset = root.join("dataset", JoinType.INNER);
            return cb.or(
                    cb.like(cb.lower(root.get("variable")), like),
                    cb.like(cb.lower(root.get("unit")), like),
                    cb.like(cb.lower(dataset.get("name")), like),
                    cb.like(cb.lower(cb.coalesce(dataset.get("source"), "")), like));
        };
    }

    public static Specification<MeasurementSeries> hasKind(DatasetKind kind) {
        return kind == null ? null : (root, query, cb) -> cb.equal(root.get("datasetKind"), kind);
    }

    public static Specification<MeasurementSeries> inDataset(String datasetName) {
        if (datasetName == null || datasetName.isBlank()) {
            return null;
        }
        String name = datasetName.trim();
        return (root, query, cb) -> cb.equal(root.join("dataset", JoinType.INNER).get("name"), name);
    }

    public static Specification<MeasurementSeries> onlyTargets(Boolean onlyTargets) {
        if (onlyTargets == null || !onlyTargets) {
            return null;
        }
        return (root, query, cb) -> cb.isTrue(root.get("target"));
    }
}
