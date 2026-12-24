package com.jobmeet.notification.repository;

import com.jobmeet.notification.entity.NotificationMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NotificationMessageRepository extends JpaRepository<NotificationMessage, Long> {
    boolean existsByEventId(String eventId);
    List<NotificationMessage> findByUserIdOrderByCreatedAtDesc(Long userId);
}
