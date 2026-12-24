package com.jobmeet.notification.listener;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobmeet.common.kafka.KafkaTopics;
import com.jobmeet.notification.entity.NotificationMessage;
import com.jobmeet.notification.repository.NotificationMessageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

@Component
public class NotificationKafkaListener {

    private static final Logger log = LoggerFactory.getLogger(NotificationKafkaListener.class);

    private final NotificationMessageRepository repo;
    private final ObjectMapper objectMapper;

    public NotificationKafkaListener(NotificationMessageRepository repo, ObjectMapper objectMapper) {
        this.repo = repo;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = KafkaTopics.NOTIFICATION_DISPATCH, groupId = "jobmeet-notification-group")
    public void onNotificationEvent(String rawMessage) {
        try {
            Map<String, Object> map = objectMapper.readValue(rawMessage, new TypeReference<>() {});
            Object rawEventId = map.get("eventId");
            String eventId = rawEventId != null && !String.valueOf(rawEventId).isBlank()
                    ? String.valueOf(rawEventId).trim() : "kafka-" + UUID.randomUUID();
            if (eventId.length() > 64) {
                eventId = eventId.substring(0, 64);
            }
            if (repo.existsByEventId(eventId)) {
                return;
            }
            Long userId = parseUserId(map.get("userId"));
            if (userId == null) {
                log.warn("Skipped Kafka notification event {} due to missing or invalid userId", eventId);
                return;
            }
            Object rawCategory = map.get("category");
            Object rawTitle = map.get("title");
            Object rawContent = map.get("content");
            String title = rawTitle != null && !String.valueOf(rawTitle).isBlank() ? String.valueOf(rawTitle).trim() : "平台通知";
            if (title.length() > 128) {
                title = title.substring(0, 128);
            }
            NotificationMessage msg = new NotificationMessage();
            msg.setEventId(eventId);
            msg.setUserId(userId);
            msg.setCategory((rawCategory != null && !String.valueOf(rawCategory).isBlank() ? String.valueOf(rawCategory).trim() : "SYSTEM").toUpperCase());
            msg.setTitle(title);
            msg.setContent(rawContent != null ? String.valueOf(rawContent) : "");
            msg.setIsRead(0);
            repo.save(msg);
        } catch (Exception ex) {
            log.warn("Failed to process Kafka notification event: {}", ex.getMessage());
        }
    }

    private Long parseUserId(Object raw) {
        if (raw instanceof Number n) {
            return n.longValue();
        }
        if (raw instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }
}
