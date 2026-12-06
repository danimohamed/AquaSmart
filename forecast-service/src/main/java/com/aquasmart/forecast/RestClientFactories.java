package com.aquasmart.forecast;

import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Shared request factory for the forecast-service clients. Each client
 * (<i>measurement</i>, <i>ai-inference</i>, <i>alert</i>) narrows the read
 * timeout to what its own call needs; the connect timeout is always 2 s so a
 * missing service fails fast.
 */
final class RestClientFactories {

    private RestClientFactories() {
    }

    static RestClient.Builder withTimeouts(RestClient.Builder builder, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(readTimeout);
        return builder.requestFactory(factory);
    }
}
