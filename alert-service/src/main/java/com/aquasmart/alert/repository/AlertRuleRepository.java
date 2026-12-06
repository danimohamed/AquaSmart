package com.aquasmart.alert.repository;

import com.aquasmart.alert.domain.AlertRule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AlertRuleRepository extends JpaRepository<AlertRule, UUID> {

    List<AlertRule> findAllByOrderByCreatedAtDesc();

    List<AlertRule> findBySeriesId(UUID seriesId);

    List<AlertRule> findByEnabledTrue();

    boolean existsBySeriesIdAndMetricAndEventSource(UUID seriesId, com.aquasmart.alert.domain.Metric metric,
                                                    com.aquasmart.alert.domain.EventSource eventSource);
}
