package com.aquasmart.alert.service;

import com.aquasmart.alert.domain.Alert;
import com.aquasmart.alert.domain.Notification;
import com.aquasmart.alert.repository.NotificationRepository;
import com.aquasmart.alert.service.notify.NotificationChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Delivers an alert over every channel selected by the rule and records one
 * {@link Notification} row per attempt. A failing channel is recorded as FAILED
 * and never aborts the others.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final List<NotificationChannel> channels;
    private final NotificationRepository notifications;

    public NotificationService(List<NotificationChannel> channels, NotificationRepository notifications) {
        this.channels = channels;
        this.notifications = notifications;
    }

    /**
     * Send the alert through the rule's notification preferences.
     */
    public void notify(Alert alert) {
        for (NotificationChannel channel : channels) {
            if (!selected(alert, channel.channelName())) {
                continue;
            }
            String recipient = recipient(alert, channel.channelName());
            Notification.NotificationStatus status;
            String detail;
            try {
                Optional<String> result = channel.send(alert);
                status = result.isPresent() ? Notification.NotificationStatus.SENT
                        : Notification.NotificationStatus.SKIPPED;
                detail = result.orElse("channel not configured for this rule");
            } catch (Exception ex) {
                status = Notification.NotificationStatus.FAILED;
                detail = ex.getClass().getSimpleName() + ": " + ex.getMessage();
                log.warn("Notification channel {} failed for alert {}: {}", channel.channelName(), alert.getId(),
                        detail);
            }
            notifications.save(new Notification(alert, Notification.Channel.valueOf(channel.channelName()),
                    recipient, status, detail));
        }
    }

    private static boolean selected(Alert alert, String channel) {
        return switch (channel) {
            case "CONSOLE" -> alert.getRule().isNotifyConsole();
            case "WEBHOOK" -> alert.getRule().getNotifyWebhook() != null
                    && !alert.getRule().getNotifyWebhook().isBlank();
            case "EMAIL" -> alert.getRule().getNotifyEmail() != null
                    && !alert.getRule().getNotifyEmail().isBlank();
            default -> false;
        };
    }

    private static String recipient(Alert alert, String channel) {
        return switch (channel) {
            case "WEBHOOK" -> alert.getRule().getNotifyWebhook();
            case "EMAIL" -> alert.getRule().getNotifyEmail();
            default -> null;
        };
    }
}
