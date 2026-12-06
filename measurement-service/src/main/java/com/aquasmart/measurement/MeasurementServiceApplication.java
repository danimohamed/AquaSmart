package com.aquasmart.measurement;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * AquaSmart measurement-service: imports, validates and serves the measurement
 * series and their observations (PostgreSQL schema {@code measurement}).
 */
@SpringBootApplication
public class MeasurementServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(MeasurementServiceApplication.class, args);
    }
}
