package com.aquasmart.measurement.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * A single observation of one variable of a series at a given instant. Values
 * are stored as {@code DECIMAL(18,6)} so that discharge (ft³/s) and consumption
 * (m³) are represented without floating-point drift.
 */
@Entity
@Table(name = "observations",
        indexes = {
                @Index(name = "idx_obs_series_timestamp", columnList = "series_id,observed_at", unique = true),
                @Index(name = "idx_obs_observed_at", columnList = "observed_at")
        })
public class Observation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "series_id", nullable = false)
    private MeasurementSeries series;

    @Column(name = "observed_at", nullable = false)
    private Instant observedAt;

    @Column(name = "value_num", nullable = false, precision = 18, scale = 6)
    private java.math.BigDecimal value;

    @Column(name = "import_job_id")
    private UUID importJobId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Observation() {
    }

    public Observation(MeasurementSeries series, Instant observedAt, java.math.BigDecimal value, UUID importJobId) {
        this.series = series;
        this.observedAt = observedAt;
        this.value = value;
        this.importJobId = importJobId;
    }

    public Long getId() {
        return id;
    }

    public MeasurementSeries getSeries() {
        return series;
    }

    public Instant getObservedAt() {
        return observedAt;
    }

    public java.math.BigDecimal getValue() {
        return value;
    }

    public UUID getImportJobId() {
        return importJobId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
