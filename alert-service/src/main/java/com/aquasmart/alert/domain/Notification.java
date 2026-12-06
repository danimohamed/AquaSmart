package com.aquasmart.alert.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.UUID;

/**
 * Delivery attempt of one alert over one channel. The recipient preferences
 * (console/webhook/e-mail) come from the rule that raised the alert.
 */
@Entity
@Table(name = "notifications",
        indexes = {
                @Index(name = "idx_notifications_alert", columnList = "alert_id"),
                @Index(name = "idx_notifications_created", columnList = "created_at")
        })
public class Notification {

    public enum Channel {
        WEBHOOK,
        EMAIL,
        CONSOLE
    }

    public enum NotificationStatus {
        SENT,
        FAILED,
        SKIPPED
    }

    @Id
    @UuidGenerator
    private UUID id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "alert_id", nullable = false)
    private Alert alert;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Channel channel;

    @Column(length = 200)
    private String recipient;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private NotificationStatus status;

    @Column(length = 1000)
    private String detail;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Notification() {
    }

    public Notification(Alert alert, Channel channel, String recipient, NotificationStatus status,
                        String detail) {
        this.alert = alert;
        this.channel = channel;
        this.recipient = recipient;
        this.status = status;
        this.detail = detail == null ? null : detail.substring(0, Math.min(detail.length(), 1000));
    }

    public UUID getId() {
        return id;
    }

    public Alert getAlert() {
        return alert;
    }

    public Channel getChannel() {
        return channel;
    }

    public String getRecipient() {
        return recipient;
    }

    public NotificationStatus getStatus() {
        return status;
    }

    public String getDetail() {
        return detail;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
