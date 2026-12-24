package com.jobmeet.interview.repository;

import com.jobmeet.interview.entity.JobOffer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface JobOfferRepository extends JpaRepository<JobOffer, Long> {
    List<JobOffer> findByCandidateIdOrderByCreatedAtDesc(Long candidateId);
    List<JobOffer> findByCompanyIdOrderByCreatedAtDesc(Long companyId);
    Optional<JobOffer> findByApplicationId(Long applicationId);
}
