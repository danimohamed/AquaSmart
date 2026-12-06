package com.aquasmart.measurement.domain;

import com.aquasmart.common.api.DatasetKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One imported {@code (dataset, variable)} pair: the unit of work of the
 * forecasting workflow. It records the physical meaning of the values
 * ({@link DatasetKind}) so that, for example, a meteorological proxy can never
 * be mistaken for water consumption.
 */
@Entity
@Table(name = "measurement_series",
        indexes = {
                @Index(name = "idx_series_dataset_kind", columnList = "dataset_kind"),
                @Index(name = "idx_series_variable", columnList = "variable"),
                @Index(name = "idx_series_dataset_variable", columnList = "dataset_id,variable", unique = true)
        })
public class MeasurementSeries {

    @Id
    @UuidGenerator
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "dataset_id", nullable = false)
    private Dataset dataset;

    @Column(nullable = false, length = 120)
    private String variable;

    @Column(nullable = false, length = 40)
    private String unit;

    @Enumerated(EnumType.STRING)
    @Column(name = "dataset_kind", nullable = false, length = 40)
    private DatasetKind datasetKind;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Frequency frequency;

    @Column(name = "is_target", nullable = false)
    private boolean target;

    @Column(name = "value_min")
    private Double valueMin;

    @Column(name = "value_max")
    private Double valueMax;

    @Column(name = "value_mean")
    private Double valueMean;

    @Column(name = "value_stddev")
    private Double valueStddev;

    @Column(name = "observation_count", nullable = false)
    private long observationCount;

    @Column(name = "start_at")
    private Instant startAt;

    @Column(name = "end_at")
    private Instant endAt;

    @Column(name = "skipped_rows", nullable = false)
    private int skippedRows;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MeasurementSeries() {
    }

    public MeasurementSeries(Dataset dataset, String variable, String unit, DatasetKind datasetKind,
                             Frequency frequency, boolean target) {
        this.dataset = dataset;
        this.variable = variable;
        this.unit = unit;
        this.datasetKind = datasetKind;
        this.frequency = frequency;
        this.target = target;
    }

    public void applyStatistics(long count, Instant start, Instant end, Double min, Double max,
                                Double mean, Double stddev, int skipped) {
        this.observationCount = count;
        this.startAt = start;
        this.endAt = end;
        this.valueMin = min;
        this.valueMax = max;
        this.valueMean = mean;
        this.valueStddev = stddev;
        this.skippedRows = skipped;
    }

    public UUID getId() {
        return id;
    }

    public Dataset getDataset() {
        return dataset;
    }

    public String getVariable() {
        return variable;
    }

    public String getUnit() {
        return unit;
    }

    public DatasetKind getDatasetKind() {
        return datasetKind;
    }

    public Frequency getFrequency() {
        return frequency;
    }

    public boolean isTarget() {
        return target;
    }

    public Double getValueMin() {
        return valueMin;
    }

    public Double getValueMax() {
        return valueMax;
    }

    public Double getValueMean() {
        return valueMean;
    }

    public Double getValueStddev() {
        return valueStddev;
    }

    public long getObservationCount() {
        return observationCount;
    }

    public Instant getStartAt() {
        return startAt;
    }

    public Instant getEndAt() {
        return endAt;
    }

    public int getSkippedRows() {
        return skippedRows;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    /**
     * Convenience for the API layer: the first day covered by the series.
     */
    public LocalDate getStartDate() {
        return startAt == null ? null : LocalDate.ofInstant(startAt, java.time.ZoneOffset.UTC);
    }
}
