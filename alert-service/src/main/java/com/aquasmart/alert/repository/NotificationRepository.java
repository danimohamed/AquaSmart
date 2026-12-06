package com.aquasmart.alert.repository;

import com.aquasmart.alert.domain.Notification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    List<Notification> findByAlertIdOrderByCreatedAtDesc(UUID alertId);
}
