package com.aquasmart.measurement.repository;

import com.aquasmart.common.api.DatasetKind;
import com.aquasmart.measurement.domain.MeasurementSeries;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MeasurementSeriesRepository extends JpaRepository<MeasurementSeries, UUID>,
        JpaSpecificationExecutor<MeasurementSeries> {

    Optional<MeasurementSeries> findByDatasetIdAndVariable(UUID datasetId, String variable);

    boolean existsByDatasetIdAndVariable(UUID datasetId, String variable);

    Page<MeasurementSeries> findByDatasetKind(DatasetKind kind, Pageable pageable);

    @Query("select s from MeasurementSeries s join fetch s.dataset where s.id = :id")
    Optional<MeasurementSeries> findDetailedById(@Param("id") UUID id);

    @Query("select s from MeasurementSeries s join fetch s.dataset")
    List<MeasurementSeries> findAllDetailed();

    long countByDatasetId(UUID datasetId);

    List<MeasurementSeries> findByDatasetIdOrderByTargetDescVariableAsc(UUID datasetId);
}

