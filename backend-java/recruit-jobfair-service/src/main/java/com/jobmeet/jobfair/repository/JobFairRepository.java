package com.jobmeet.jobfair.repository;

import com.jobmeet.jobfair.entity.JobFair;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JobFairRepository extends JpaRepository<JobFair, Long> {
}
