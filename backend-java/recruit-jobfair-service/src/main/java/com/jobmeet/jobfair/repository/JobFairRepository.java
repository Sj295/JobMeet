package com.jobmeet.jobfair.repository;

import com.jobmeet.jobfair.entity.JobFair;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import java.util.Optional;

public interface JobFairRepository extends JpaRepository<JobFair, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from JobFair f where f.id = :id")
    Optional<JobFair> lockById(Long id);
}
