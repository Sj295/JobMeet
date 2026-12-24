package com.jobmeet.application.repository;

import com.jobmeet.application.entity.JobApplication;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface JobApplicationRepository extends JpaRepository<JobApplication, Long> {
    Optional<JobApplication> findByCandidateIdAndJobId(Long candidateId, Long jobId);
    Optional<JobApplication> findByIdempotencyKey(String idempotencyKey);
    List<JobApplication> findByCompanyIdOrderByCreatedAtDesc(Long companyId);
    List<JobApplication> findByCandidateIdOrderByCreatedAtDesc(Long candidateId);
}
