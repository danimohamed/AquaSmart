package com.aquasmart.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Scope;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Service-to-service HTTP client with hard connect/read timeouts taken from
 * environment variables ({@code AQUASMART_HTTP_CONNECT_TIMEOUT_MS},
 * {@code AQUASMART_HTTP_READ_TIMEOUT_MS}). A slow dependency therefore fails
 * fast with a 503 instead of blocking a request thread indefinitely.
 *
 * <p>The shared builder is a lazily created prototype registered only when no
 * other builder exists, so services that declare their own timeouts (e.g. the
 * forecast-service) can replace it without conflicting.</p>
 */
@Configuration
public class HttpClientConfig {

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean(RestClient.Builder.class)
    @Lazy
    @Scope("prototype")
    public RestClient.Builder aquasmartRestClientBuilder(
            @Value("${aquasmart.http.connect-timeout-ms:2000}") long connectTimeoutMs,
            @Value("${aquasmart.http.read-timeout-ms:60000}") long readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return RestClient.builder().requestFactory(factory);
    }
}
