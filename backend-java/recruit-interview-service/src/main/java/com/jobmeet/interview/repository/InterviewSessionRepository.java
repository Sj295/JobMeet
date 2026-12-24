package com.jobmeet.interview.repository;

import com.jobmeet.interview.entity.InterviewSession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface InterviewSessionRepository extends JpaRepository<InterviewSession, Long> {
    List<InterviewSession> findByCompanyIdOrderByCreatedAtDesc(Long companyId);
    List<InterviewSession> findByCandidateIdOrderByCreatedAtDesc(Long candidateId);
    List<InterviewSession> findByApplicationIdOrderByCreatedAtDesc(Long applicationId);
}
