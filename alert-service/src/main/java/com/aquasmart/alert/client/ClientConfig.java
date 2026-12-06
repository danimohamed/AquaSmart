package com.aquasmart.alert.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Scope;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * HTTP clients of the alert-service (measurement + forecast). Connect timeout
 * 2 s, read timeout 30 s, both overridable by environment variables.
 */
@Configuration
public class ClientConfig {

    @Bean
    @Lazy
    @Scope("prototype")
    public RestClient.Builder aquasmartRestClientBuilder(
            @Value("${aquasmart.http.connect-timeout-ms:2000}") long connectTimeoutMs,
            @Value("${aquasmart.http.read-timeout-ms:30000}") long readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return RestClient.builder().requestFactory(factory);
    }
}
