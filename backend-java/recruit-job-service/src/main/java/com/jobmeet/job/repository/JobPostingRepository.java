package com.jobmeet.job.repository;

import com.jobmeet.job.entity.JobPosting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

public interface JobPostingRepository extends JpaRepository<JobPosting, Long> {
    @Transactional
    @Modifying
    @Query("update JobPosting j set j.viewCount = j.viewCount + 1 where j.id = :id")
    int countView(Long id);

    List<JobPosting> findByCompanyIdOrderByCreatedAtDesc(Long companyId);
    List<JobPosting> findByStatusOrderByCreatedAtDesc(String status);
}
