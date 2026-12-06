package com.aquasmart.alert.service.notify;

import com.aquasmart.alert.domain.Alert;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Structured console notification: the demo transport, and the fallback when
 * no webhook or e-mail is configured on the rule.
 */
@Component
public class ConsoleNotificationChannel implements NotificationChannel {

    private static final Logger log = LoggerFactory.getLogger("aquasmart.alert.notifications");

    private final boolean enabled;

    public ConsoleNotificationChannel(@Value("${aquasmart.alerts.notifier.console-enabled:true}") boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public String channelName() {
        return "CONSOLE";
    }

    @Override
    public Optional<String> send(Alert alert) {
        if (!enabled) {
            return Optional.empty();
        }
        String label = alert.getRule().getSeriesLabel() == null ? alert.getSeriesId().toString()
                : alert.getRule().getSeriesLabel();
        log.info("[{}] {} alert on {} [{}] — {} {} {} (event {}, {}x)",
                alert.getEventSource(), alert.getSeverity(), label, alert.getRule().getDatasetKind(),
                alert.getDirection(), alert.getObservedValue() + " " + alert.getUnit(), alert.getMessage(),
                alert.getEventAt(), alert.getOccurrences());
        return Optional.of("logged to the application console");
    }
}
