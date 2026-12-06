package com.aquasmart.forecast.client;

import com.aquasmart.common.error.ServiceUnavailableException;
import com.aquasmart.common.error.UpstreamServiceException;
import com.aquasmart.forecast.client.UpstreamContracts.InferenceHealthDto;
import com.aquasmart.forecast.client.UpstreamContracts.InferenceModelDto;
import com.aquasmart.forecast.client.UpstreamContracts.InferenceModelsDto;
import com.aquasmart.forecast.client.UpstreamContracts.InferenceResponseDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Client of the FastAPI ai-inference service. The read timeout is long enough
 * for the first call to load and warm a model, and every failure is translated
 * into the shared error contract (503 when the service is down, 502 when it
 * rejects the payload).
 */
@Component
public class InferenceClient {

    private final RestClient restClient;

    public InferenceClient(RestClient.Builder builder,
                           @Value("${aquasmart.clients.inference.base-url}") String baseUrl,
                           @Value("${aquasmart.clients.inference.timeout-ms:60000}") long timeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(2000));
        factory.setReadTimeout(Duration.ofMillis(timeoutMs));
        this.restClient = builder.baseUrl(baseUrl).requestFactory(factory).build();
    }

    public InferenceHealthDto health() {
        return call("GET /health", () -> restClient.get().uri("/health").retrieve().body(InferenceHealthDto.class));
    }

    /**
     * Full registry entry ({@code GET /models/{id}}), including feature order,
     * architecture and the scaler statistics.
     */
    public Map<String, Object> modelDetail(String modelId) {
        return call("GET /models/" + modelId,
                () -> restClient.get().uri("/models/{id}", modelId).retrieve().body(new org.springframework.core.ParameterizedTypeReference<Map<String, Object>>() {
                }));
    }

    public List<InferenceModelDto> models() {
        InferenceModelsDto dto = call("GET /models",
                () -> restClient.get().uri("/models").retrieve().body(InferenceModelsDto.class));
        return dto == null || dto.models() == null ? List.of() : dto.models();
    }

    /**
     * Reference timeline metadata ({@code GET /reference/{dataset}}): what the
     * researched snapshot covers for a dataset and what live append is allowed.
     */
    public Map<String, Object> reference(String dataset) {
        return call("GET /reference/" + dataset,
                () -> restClient.get().uri("/reference/{dataset}", dataset).retrieve()
                        .body(new org.springframework.core.ParameterizedTypeReference<Map<String, Object>>() {
                        }));
    }

    /**
     * Explicit-history prediction: {@code values} are ordered by the model's
     * feature list (documented in the registry).
     */
    public InferenceResponseDto predict(String modelId, List<String> timestamps, List<double[]> values) {
        Map<String, Object> body = Map.of(
                "model_id", modelId,
                "timestamps", timestamps,
                "values", values);
        return post(body);
    }

    /**
     * Reference-history prediction (snapshot, optionally extended live for USGS).
     */
    public InferenceResponseDto predictFromReference(String modelId, String referenceSource, String beforeTimestamp) {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("model_id", modelId);
        body.put("use_reference_history", true);
        body.put("reference_source", referenceSource == null ? "snapshot" : referenceSource);
        if (beforeTimestamp != null) {
            body.put("before_timestamp", beforeTimestamp);
        }
        return post(body);
    }

    private InferenceResponseDto post(Map<String, Object> body) {
        return call("POST /predict",
                () -> restClient.post().uri("/predict").body(body).retrieve().body(InferenceResponseDto.class));
    }

    private <T> T call(String operation, java.util.function.Supplier<T> supplier) {
        try {
            T result = supplier.get();
            if (result == null) {
                throw new UpstreamServiceException("ai-inference returned an empty body for " + operation, null);
            }
            return result;
        } catch (org.springframework.web.client.ResourceAccessException ex) {
            throw new ServiceUnavailableException("INFERENCE_UNAVAILABLE",
                    "ai-inference is unreachable or timed out (" + operation + ")",
                    Map.of("service", "ai-inference", "cause", ex.getClass().getSimpleName()));
        } catch (org.springframework.web.client.RestClientResponseException ex) {
            throw new UpstreamServiceException("INFERENCE_REJECTED",
                    "ai-inference rejected the request (HTTP " + ex.getStatusCode().value() + "): "
                            + ex.getResponseBodyAsString(),
                    Map.of("service", "ai-inference", "status", ex.getStatusCode().value()), ex);
        }
    }
}
