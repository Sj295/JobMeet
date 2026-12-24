package com.jobmeet.application.repository;

import com.jobmeet.application.entity.ApplicationEventLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ApplicationEventLogRepository extends JpaRepository<ApplicationEventLog, Long> {
    boolean existsByEventId(String eventId);
    List<ApplicationEventLog> findByApplicationIdOrderByCreatedAtAsc(Long applicationId);
}
