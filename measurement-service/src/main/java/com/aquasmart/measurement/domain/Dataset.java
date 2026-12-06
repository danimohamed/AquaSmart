package com.aquasmart.measurement.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.UUID;

/**
 * A logical dataset (Jena Climate, USGS Potomac, KIT/Siemens water demand, or a
 * user-uploaded file). Datasets are never merged: their units and physical
 * meanings differ.
 */
@Entity
@Table(name = "datasets", indexes = @Index(name = "idx_datasets_name", columnList = "name", unique = true))
public class Dataset {

    @Id
    @UuidGenerator
    private UUID id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(length = 200)
    private String source;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Dataset() {
    }

    public Dataset(String name, String description, String source) {
        this.name = name;
        this.description = description;
        this.source = source;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getSource() {
        return source;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
