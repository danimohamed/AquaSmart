package com.aquasmart.measurement.domain;

import com.aquasmart.common.api.DatasetKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.UUID;

/**
 * Audit record of one {@code POST /api/data/import} call: which file, which
 * format, how many rows were accepted/skipped and the resulting series.
 */
@Entity
@Table(name = "import_jobs", indexes = @Index(name = "idx_import_jobs_created", columnList = "created_at"))
public class ImportJob {

    @Id
    @UuidGenerator
    private UUID id;

    @Column(name = "dataset_name", nullable = false, length = 120)
    private String datasetName;

    @Column(nullable = false, length = 10)
    private String format;

    @Column(name = "file_name", length = 255)
    private String fileName;

    @Enumerated(EnumType.STRING)
    @Column(name = "dataset_kind", nullable = false, length = 40)
    private DatasetKind datasetKind;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Frequency frequency;

    @Column(name = "total_rows", nullable = false)
    private int totalRows;

    @Column(name = "inserted_rows", nullable = false)
    private int insertedRows;

    @Column(name = "skipped_rows", nullable = false)
    private int skippedRows;

    @Column(name = "series_count", nullable = false)
    private int seriesCount;

    @Column(name = "dataset_id")
    private UUID datasetId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ImportJob() {
    }

    public ImportJob(String datasetName, String format, String fileName, DatasetKind datasetKind,
                     Frequency frequency) {
        this.datasetName = datasetName;
        this.format = format;
        this.fileName = fileName;
        this.datasetKind = datasetKind;
        this.frequency = frequency;
    }

    public void complete(UUID datasetId, int totalRows, int insertedRows, int skippedRows, int seriesCount) {
        this.datasetId = datasetId;
        this.totalRows = totalRows;
        this.insertedRows = insertedRows;
        this.skippedRows = skippedRows;
        this.seriesCount = seriesCount;
    }

    public UUID getId() {
        return id;
    }

    public String getDatasetName() {
        return datasetName;
    }

    public String getFormat() {
        return format;
    }

    public String getFileName() {
        return fileName;
    }

    public DatasetKind getDatasetKind() {
        return datasetKind;
    }

    public Frequency getFrequency() {
        return frequency;
    }

    public int getTotalRows() {
        return totalRows;
    }

    public int getInsertedRows() {
        return insertedRows;
    }

    public int getSkippedRows() {
        return skippedRows;
    }

    public int getSeriesCount() {
        return seriesCount;
    }

    public UUID getDatasetId() {
        return datasetId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
