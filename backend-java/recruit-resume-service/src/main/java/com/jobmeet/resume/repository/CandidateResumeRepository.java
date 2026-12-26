package com.jobmeet.resume.repository;

import com.jobmeet.resume.entity.CandidateResume;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

public interface CandidateResumeRepository extends JpaRepository<CandidateResume, Long> {
    List<CandidateResume> findByUserIdOrderByUpdatedAtDesc(Long userId);

    // 模型请求期间不占用数据库事务，返回后只更新本次诊断的字段。
    @Transactional
    @Modifying
    @Query("""
            update CandidateResume r set r.aiDiagnosisScore = :score, r.aiDiagnosisJson = :diagnosis,
                r.updatedAt = CURRENT_TIMESTAMP
            where r.id = :id and r.updatedAt = :previousUpdate
            """)
    int saveDiagnosis(Long id, LocalDateTime previousUpdate, int score, String diagnosis);
}
