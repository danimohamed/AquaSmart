package com.aquasmart.forecast.repository;

import com.aquasmart.forecast.domain.Prediction;
import com.aquasmart.forecast.domain.PredictionStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PredictionRepository extends JpaRepository<Prediction, UUID>,
        JpaSpecificationExecutor<Prediction> {

    @Query("select p from Prediction p join fetch p.modelVersion where p.id = :id")
    Optional<Prediction> findDetailedById(@Param("id") UUID id);

    @EntityGraph(attributePaths = {"modelVersion"})
    Page<Prediction> findBySeriesId(UUID seriesId, Pageable pageable);

    long countBySeriesId(UUID seriesId);

    long countByStatus(PredictionStatus status);
}
