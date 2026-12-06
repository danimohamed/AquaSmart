package com.aquasmart.measurement.repository;

import com.aquasmart.measurement.domain.Dataset;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface DatasetRepository extends JpaRepository<Dataset, UUID> {

    Optional<Dataset> findByName(String name);

    boolean existsByName(String name);
}
