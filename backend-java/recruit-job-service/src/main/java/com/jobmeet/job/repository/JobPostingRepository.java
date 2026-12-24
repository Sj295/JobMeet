package com.jobmeet.job.repository;

import com.jobmeet.job.entity.JobPosting;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface JobPostingRepository extends JpaRepository<JobPosting, Long> {
    List<JobPosting> findByCompanyIdOrderByCreatedAtDesc(Long companyId);
    List<JobPosting> findByStatusOrderByCreatedAtDesc(String status);
}
