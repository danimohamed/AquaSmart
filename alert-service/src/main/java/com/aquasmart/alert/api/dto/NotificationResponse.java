package com.aquasmart.alert.api.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Notification delivery record attached to an alert.
 */
public record NotificationResponse(UUID id, String channel, String recipient, String status, String detail,
                                   Instant createdAt) {
}
