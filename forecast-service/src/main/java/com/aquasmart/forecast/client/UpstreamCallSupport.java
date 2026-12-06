package com.aquasmart.forecast.client;

import com.aquasmart.common.error.ServiceUnavailableException;
import com.aquasmart.common.error.UpstreamServiceException;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Shared error translation for outbound calls: a timeout/connection failure
 * becomes 503, an upstream 4xx/5xx a 502 carrying the upstream message.
 */
abstract class UpstreamCallSupport {

    protected <T> T call(String service, Supplier<T> operation) {
        try {
            return operation.get();
        } catch (ResourceAccessException ex) {
            throw new ServiceUnavailableException("UPSTREAM_UNAVAILABLE",
                    service + " is unreachable (" + rootMessage(ex) + ")",
                    Map.of("service", service));
        } catch (HttpClientErrorException | org.springframework.web.client.HttpServerErrorException ex) {
            throw new UpstreamServiceException("UPSTREAM_ERROR",
                    service + " answered " + ex.getStatusCode() + ": " + upstreamMessage(ex),
                    Map.of("service", service, "status", ex.getStatusCode().value()), ex);
        }
    }

    protected static String rootMessage(Throwable ex) {
        Throwable current = ex;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current.getClass().getSimpleName() + (current.getMessage() == null ? "" : ": " + current.getMessage());
    }

    protected static String upstreamMessage(org.springframework.web.client.HttpStatusCodeException ex) {
        try {
            byte[] body = ex.getResponseBodyAsByteArray();
            return body == null ? ex.getStatusText() : new String(body, StandardCharsets.UTF_8);
        } catch (RuntimeException ignored) {
            return ex.getStatusText();
        }
    }

    protected static HttpStatusCode codeOf(org.springframework.web.client.HttpStatusCodeException ex) {
        return ex.getStatusCode();
    }

    protected RestClient client(RestClient.Builder builder, String baseUrl) {
        return builder.baseUrl(baseUrl).build();
    }
}
