package com.aquasmart.forecast.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Fire-and-forget notification to alert-service after a forecast has been
 * stored. Alerts are a secondary concern: a failure here is logged (the
 * alert-service also polls the forecast history) but never fails the forecast.
 */
@Component
public class AlertClient {

    private static final Logger log = LoggerFactory.getLogger(AlertClient.class);

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.amqp.rabbit.core.RabbitTemplate broker;
    @Value("${aquasmart.events.enabled:false}")
    private boolean publish;

    private final RestClient restClient;
    private final boolean enabled;

    public AlertClient(RestClient.Builder builder,
                       @Value("${aquasmart.clients.alert.base-url}") String baseUrl,
                       @Value("${aquasmart.clients.alert.username:}") String username,
                       @Value("${aquasmart.clients.alert.password:}") String password,
                       @Value("${aquasmart.clients.alert.enabled:true}") boolean enabled) {
        RestClient.Builder client = builder.baseUrl(baseUrl);
        if (username != null && !username.isBlank()) {
            String token = Base64.getEncoder().encodeToString(
                    (username + ":" + (password == null ? "" : password)).getBytes(StandardCharsets.UTF_8));
            client = client.defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + token);
        }
        this.restClient = client.build();
        this.enabled = enabled;
    }

    /**
     * @return {@code true} when the alert-service accepted the evaluation request
     */
    public boolean evaluate(java.util.UUID predictionId) {
        if (!enabled) {
            return false;
        }
        if (publish && broker != null) {
            try {
                broker.convertAndSend("aquasmart.forecasts", "", predictionId.toString());
                return true;
            } catch (RuntimeException failure) {
                log.warn("Forecast event {} failed, using direct alert evaluation", predictionId, failure);
            }
        }
        try {
            restClient.post()
                    .uri("/api/evaluations/forecast/{id}", predictionId)
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RuntimeException ex) {
            log.warn("alert-service evaluation for prediction {} failed: {}", predictionId, ex.getMessage());
            return false;
        }
    }
}
