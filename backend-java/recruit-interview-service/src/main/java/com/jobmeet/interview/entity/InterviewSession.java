package com.jobmeet.interview.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "interview_session")
public class InterviewSession {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "job_id", nullable = false)
    private Long jobId;

    @Column(name = "job_title", nullable = false, length = 128)
    private String jobTitle;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "recruiter_id", nullable = false)
    private Long recruiterId;

    @Column(name = "candidate_id", nullable = false)
    private Long candidateId;

    @Column(name = "candidate_name", nullable = false, length = 64)
    private String candidateName;

    @Column(name = "interview_type", nullable = false, length = 32)
    private String interviewType = "AI_INTERVIEW";

    @Column(nullable = false, length = 32)
    private String status = "INVITED";

    @Column(name = "current_stage", nullable = false, length = 32)
    private String currentStage = "OPENING";

    @Column(name = "current_round", nullable = false)
    private Integer currentRound = 0;

    @Column(name = "max_rounds", nullable = false)
    private Integer maxRounds = 5;

    @Column(name = "scheduled_at")
    private LocalDateTime scheduledAt;

    @Column(name = "messages_json", columnDefinition = "JSON")
    private String messagesJson = "[]";

    @Column(name = "overall_score")
    private Double overallScore;

    @Column(length = 32)
    private String recommendation;

    @Column(name = "evaluation_report_json", columnDefinition = "JSON")
    private String evaluationReportJson;

    @Column(name = "score_engine", length = 32)
    private String scoreEngine;

    @Column(name = "callback_event_id", length = 128)
    private String callbackEventId;

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    private LocalDateTime updatedAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getApplicationId() { return applicationId; }
    public void setApplicationId(Long applicationId) { this.applicationId = applicationId; }
    public Long getJobId() { return jobId; }
    public void setJobId(Long jobId) { this.jobId = jobId; }
    public String getJobTitle() { return jobTitle; }
    public void setJobTitle(String jobTitle) { this.jobTitle = jobTitle; }
    public Long getCompanyId() { return companyId; }
    public void setCompanyId(Long companyId) { this.companyId = companyId; }
    public Long getRecruiterId() { return recruiterId; }
    public void setRecruiterId(Long recruiterId) { this.recruiterId = recruiterId; }
    public Long getCandidateId() { return candidateId; }
    public void setCandidateId(Long candidateId) { this.candidateId = candidateId; }
    public String getCandidateName() { return candidateName; }
    public void setCandidateName(String candidateName) { this.candidateName = candidateName; }
    public String getInterviewType() { return interviewType; }
    public void setInterviewType(String interviewType) { this.interviewType = interviewType; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getCurrentStage() { return currentStage; }
    public void setCurrentStage(String currentStage) { this.currentStage = currentStage; }
    public Integer getCurrentRound() { return currentRound; }
    public void setCurrentRound(Integer currentRound) { this.currentRound = currentRound; }
    public Integer getMaxRounds() { return maxRounds; }
    public void setMaxRounds(Integer maxRounds) { this.maxRounds = maxRounds; }
    public LocalDateTime getScheduledAt() { return scheduledAt; }
    public void setScheduledAt(LocalDateTime scheduledAt) { this.scheduledAt = scheduledAt; }
    public String getMessagesJson() { return messagesJson; }
    public void setMessagesJson(String messagesJson) { this.messagesJson = messagesJson; }
    public Double getOverallScore() { return overallScore; }
    public void setOverallScore(Double overallScore) { this.overallScore = overallScore; }
    public String getRecommendation() { return recommendation; }
    public void setRecommendation(String recommendation) { this.recommendation = recommendation; }
    public String getEvaluationReportJson() { return evaluationReportJson; }
    public void setEvaluationReportJson(String evaluationReportJson) { this.evaluationReportJson = evaluationReportJson; }
    public String getScoreEngine() { return scoreEngine; }
    public void setScoreEngine(String scoreEngine) { this.scoreEngine = scoreEngine; }
    public String getCallbackEventId() { return callbackEventId; }
    public void setCallbackEventId(String callbackEventId) { this.callbackEventId = callbackEventId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
