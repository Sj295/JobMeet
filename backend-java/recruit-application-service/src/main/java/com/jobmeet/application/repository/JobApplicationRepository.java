package com.jobmeet.application.repository;

import com.jobmeet.application.entity.JobApplication;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface JobApplicationRepository extends JpaRepository<JobApplication, Long> {
    boolean existsByCompanyIdAndResumeId(Long companyId, Long resumeId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from JobApplication a where a.id = :id")
    Optional<JobApplication> lockById(Long id);
    Optional<JobApplication> findByCandidateIdAndJobId(Long candidateId, Long jobId);
    Optional<JobApplication> findByIdempotencyKey(String idempotencyKey);
    List<JobApplication> findByCompanyIdOrderByCreatedAtDesc(Long companyId);
    List<JobApplication> findByCandidateIdOrderByCreatedAtDesc(Long candidateId);
}
