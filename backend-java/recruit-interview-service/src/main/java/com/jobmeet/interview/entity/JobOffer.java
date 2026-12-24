package com.jobmeet.interview.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "job_offer")
public class JobOffer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false, unique = true)
    private Long applicationId;

    @Column(name = "interview_id")
    private Long interviewId;

    @Column(name = "job_id", nullable = false)
    private Long jobId;

    @Column(name = "job_title", nullable = false, length = 128)
    private String jobTitle;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "company_name", nullable = false, length = 128)
    private String companyName;

    @Column(name = "candidate_id", nullable = false)
    private Long candidateId;

    @Column(name = "candidate_name", nullable = false, length = 64)
    private String candidateName;

    @Column(name = "salary_monthly_k", nullable = false)
    private Integer salaryMonthlyK;

    @Column(name = "months_per_year", nullable = false)
    private Integer monthsPerYear = 15;

    @Column(name = "onboard_date", nullable = false)
    private LocalDate onboardDate;

    @Column(name = "offer_letter", columnDefinition = "TEXT")
    private String offerLetter;

    @Column(nullable = false, length = 32)
    private String status = "SENT";

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    private LocalDateTime updatedAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getApplicationId() { return applicationId; }
    public void setApplicationId(Long applicationId) { this.applicationId = applicationId; }
    public Long getInterviewId() { return interviewId; }
    public void setInterviewId(Long interviewId) { this.interviewId = interviewId; }
    public Long getJobId() { return jobId; }
    public void setJobId(Long jobId) { this.jobId = jobId; }
    public String getJobTitle() { return jobTitle; }
    public void setJobTitle(String jobTitle) { this.jobTitle = jobTitle; }
    public Long getCompanyId() { return companyId; }
    public void setCompanyId(Long companyId) { this.companyId = companyId; }
    public String getCompanyName() { return companyName; }
    public void setCompanyName(String companyName) { this.companyName = companyName; }
    public Long getCandidateId() { return candidateId; }
    public void setCandidateId(Long candidateId) { this.candidateId = candidateId; }
    public String getCandidateName() { return candidateName; }
    public void setCandidateName(String candidateName) { this.candidateName = candidateName; }
    public Integer getSalaryMonthlyK() { return salaryMonthlyK; }
    public void setSalaryMonthlyK(Integer salaryMonthlyK) { this.salaryMonthlyK = salaryMonthlyK; }
    public Integer getMonthsPerYear() { return monthsPerYear; }
    public void setMonthsPerYear(Integer monthsPerYear) { this.monthsPerYear = monthsPerYear; }
    public LocalDate getOnboardDate() { return onboardDate; }
    public void setOnboardDate(LocalDate onboardDate) { this.onboardDate = onboardDate; }
    public String getOfferLetter() { return offerLetter; }
    public void setOfferLetter(String offerLetter) { this.offerLetter = offerLetter; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
