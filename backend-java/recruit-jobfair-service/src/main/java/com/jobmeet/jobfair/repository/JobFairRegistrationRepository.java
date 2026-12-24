package com.jobmeet.jobfair.repository;

import com.jobmeet.jobfair.entity.JobFairRegistration;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface JobFairRegistrationRepository extends JpaRepository<JobFairRegistration, Long> {
    List<JobFairRegistration> findByFairId(Long fairId);
    List<JobFairRegistration> findByParticipantTypeAndParticipantId(String participantType, Long participantId);
    Optional<JobFairRegistration> findByFairIdAndParticipantTypeAndParticipantId(Long fairId, String participantType, Long participantId);
}
