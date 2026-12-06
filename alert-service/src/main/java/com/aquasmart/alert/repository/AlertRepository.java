package com.aquasmart.alert.repository;

import com.aquasmart.alert.domain.Alert;
import com.aquasmart.alert.domain.AlertStatus;
import com.aquasmart.alert.domain.Severity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AlertRepository extends JpaRepository<Alert, UUID>, JpaSpecificationExecutor<Alert> {

    Optional<Alert> findByDedupKey(String dedupKey);

    long countByStatus(AlertStatus status);

    long countByStatusAndSeverity(AlertStatus status, Severity severity);

    @Query("""
            select a from Alert a where a.status <> com.aquasmart.alert.domain.AlertStatus.RESOLVED
            and a.rule.id = :ruleId and a.direction = :direction
            """)
    List<Alert> findOpenForRuleAndDirection(@Param("ruleId") UUID ruleId,
                                            @Param("direction") com.aquasmart.alert.domain.Direction direction);

    @Query("""
            select a from Alert a where a.status <> com.aquasmart.alert.domain.AlertStatus.RESOLVED
            and a.eventSource = com.aquasmart.alert.domain.EventSource.MEASUREMENT
            and a.seriesId = :seriesId
            order by a.eventAt desc
            """)
    List<Alert> findOpenMeasured(@Param("seriesId") UUID seriesId);

    List<Alert> findTop20ByOrderByCreatedAtDesc();

    boolean existsByPredictionId(UUID predictionId);

    @Query("select max(a.createdAt) from Alert a")
    Instant lastAlertAt();
}
