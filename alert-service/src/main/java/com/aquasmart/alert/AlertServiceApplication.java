package com.aquasmart.alert;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * AquaSmart alert-service: threshold rules over measured values and forecasts,
 * alert lifecycle with deduplication, and notifications (PostgreSQL schema
 * {@code alert}).
 */
@SpringBootApplication
@EnableScheduling
public class AlertServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AlertServiceApplication.class, args);
    }
}
