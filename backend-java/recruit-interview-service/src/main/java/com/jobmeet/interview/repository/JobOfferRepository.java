package com.jobmeet.interview.repository;

import com.jobmeet.interview.entity.JobOffer;
import org.springframework.data.jpa.repository.JpaRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;

public interface JobOfferRepository extends JpaRepository<JobOffer, Long> {
    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<JobOffer> findById(Long id);

    List<JobOffer> findByCandidateIdOrderByCreatedAtDesc(Long candidateId);
    List<JobOffer> findByCompanyIdOrderByCreatedAtDesc(Long companyId);
    Optional<JobOffer> findByApplicationId(Long applicationId);
}
