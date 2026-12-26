package com.jobmeet.jobfair.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@SecondaryTable(name = "job_fair_review", pkJoinColumns = @PrimaryKeyJoinColumn(name = "registration_id"))
@Table(
        name = "job_fair_registration",
        uniqueConstraints = @UniqueConstraint(name = "uk_fair_part", columnNames = {"fair_id", "participant_type", "participant_id"})
)
public class JobFairRegistration {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "fair_id", nullable = false)
    private Long fairId;

    @Column(name = "participant_type", nullable = false, length = 32)
    private String participantType;

    @Column(name = "participant_id", nullable = false)
    private Long participantId;

    @Column(name = "participant_name", nullable = false, length = 128)
    private String participantName;

    @Column(name = "booth_no", length = 32)
    private String boothNo;

    @Column(table = "job_fair_review", name = "review_status")
    private String reviewStatus;
    public String getReviewStatus() { return reviewStatus == null ? "APPROVED" : reviewStatus; }
    public void setReviewStatus(String status) { reviewStatus = status; }

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getFairId() { return fairId; }
    public void setFairId(Long fairId) { this.fairId = fairId; }
    public String getParticipantType() { return participantType; }
    public void setParticipantType(String participantType) { this.participantType = participantType; }
    public Long getParticipantId() { return participantId; }
    public void setParticipantId(Long participantId) { this.participantId = participantId; }
    public String getParticipantName() { return participantName; }
    public void setParticipantName(String participantName) { this.participantName = participantName; }
    public String getBoothNo() { return boothNo; }
    public void setBoothNo(String boothNo) { this.boothNo = boothNo; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
