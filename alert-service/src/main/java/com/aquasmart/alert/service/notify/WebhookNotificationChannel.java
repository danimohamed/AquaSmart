package com.aquasmart.alert.service.notify;

import com.aquasmart.alert.domain.Alert;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.Optional;

/**
 * Posts the alert as JSON to the webhook configured on the rule. The URL is
 * operational configuration (stored per rule, editable through the API), never
 * a credential in source control.
 */
@Component
public class WebhookNotificationChannel implements NotificationChannel {

    private final RestClient restClient;

    public WebhookNotificationChannel(RestClient.Builder builder) {
        this.restClient = builder.build();
    }

    @Override
    public String channelName() {
        return "WEBHOOK";
    }

    @Override
    public Optional<String> send(Alert alert) {
        String url = alert.getRule().getNotifyWebhook();
        if (url == null || url.isBlank()) {
            return Optional.empty();
        }
        java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("type", "AQUASMART_ALERT");
        payload.put("alertId", alert.getId().toString());
        payload.put("seriesId", alert.getSeriesId().toString());
        payload.put("severity", alert.getSeverity().name());
        payload.put("status", alert.getStatus().name());
        payload.put("metric", alert.getMetric().name());
        payload.put("eventSource", alert.getEventSource().name());
        payload.put("direction", alert.getDirection().name());
        payload.put("threshold", alert.getThresholdValue());
        payload.put("observed", alert.getObservedValue());
        payload.put("unit", alert.getUnit());
        payload.put("eventAt", alert.getEventAt().toString());
        payload.put("message", alert.getMessage());
        payload.put("occurrences", alert.getOccurrences());
        restClient.post().uri(url).body(payload).retrieve().toBodilessEntity();
        return Optional.of("POST " + url);
    }
}
