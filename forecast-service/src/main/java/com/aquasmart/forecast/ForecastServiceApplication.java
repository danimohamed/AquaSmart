package com.aquasmart.forecast;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * AquaSmart forecast-service: orchestrates predictions between measurement-service,
 * ai-inference and alert-service, and archives every prediction with its model
 * metadata (PostgreSQL schema {@code forecast}).
 */
@SpringBootApplication
@EnableScheduling
public class ForecastServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(ForecastServiceApplication.class, args);
    }
}
