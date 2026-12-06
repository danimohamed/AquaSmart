package com.aquasmart.alert.service.notify;

import com.aquasmart.alert.domain.Alert;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * E-mail transport seam. The academic deployment has no SMTP server, so the
 * message is logged and recorded as SKIPPED (never pretended to be delivered).
 * Wiring a real {@code JavaMailSender} here requires only configuration.
 */
@Component
public class EmailNotificationChannel implements NotificationChannel {

    private static final Logger log = LoggerFactory.getLogger(EmailNotificationChannel.class);

    @Override
    public String channelName() {
        return "EMAIL";
    }

    @Override
    public Optional<String> send(Alert alert) {
        String recipient = alert.getRule().getNotifyEmail();
        if (recipient == null || recipient.isBlank()) {
            return Optional.empty();
        }
        log.info("E-mail notification for alert {} would be sent to {} (no SMTP transport configured)",
                alert.getId(), recipient);
        return Optional.empty();
    }
}
