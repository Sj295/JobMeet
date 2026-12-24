package com.jobmeet.resume.repository;

import com.jobmeet.resume.entity.CandidateResume;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CandidateResumeRepository extends JpaRepository<CandidateResume, Long> {
    List<CandidateResume> findByUserIdOrderByUpdatedAtDesc(Long userId);
}
