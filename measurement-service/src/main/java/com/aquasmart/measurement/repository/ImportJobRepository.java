package com.aquasmart.measurement.repository;

import com.aquasmart.measurement.domain.ImportJob;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ImportJobRepository extends JpaRepository<ImportJob, UUID> {
}
