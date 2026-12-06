package com.aquasmart.forecast;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Scope;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * REST clients used for the upstream calls (measurement-service, ai-inference,
 * alert-service). The builder keeps Boot's bean name so it is the only
 * candidate for injection; every client replaces the request factory with its
 * own timeouts (2 s connect, call-specific read timeout).
 */
@Configuration
public class ClientConfig {

    @Bean
    @Lazy
    @Scope("prototype")
    public RestClient.Builder aquasmartRestClientBuilder() {
        return RestClientFactories.withTimeouts(RestClient.builder(), Duration.ofSeconds(15));
    }
}
