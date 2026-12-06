package com.aquasmart.alert.service.notify;

import com.aquasmart.alert.domain.Alert;

import java.util.Optional;

/**
 * One notification transport. Implementations must never throw: a broken
 * transport must not prevent an alert from being stored.
 */
public interface NotificationChannel {

    String channelName();

    /**
     * Deliver {@code alert}.
     *
     * @return a delivery detail, or empty when the transport is not configured
     *         for this alert (which is reported as SKIPPED)
     */
    Optional<String> send(Alert alert) throws Exception;
}
