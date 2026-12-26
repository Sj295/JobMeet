package com.jobmeet.jobfair.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "job_fair")
@SecondaryTable(name = "job_fair_policy", pkJoinColumns = @PrimaryKeyJoinColumn(name = "fair_id"))
public class JobFair {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 128)
    private String title;

    @Column(nullable = false, length = 128)
    private String theme;

    @Column(nullable = false, length = 64)
    private String city;

    @Column(nullable = false, length = 32)
    private String mode = "ONLINE";

    @Column(name = "start_time", nullable = false)
    private LocalDateTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalDateTime endTime;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(table = "job_fair_policy", length = 512)
    private String address;
    @Column(table = "job_fair_policy", name = "registration_deadline")
    private LocalDateTime registrationDeadline;
    @Column(table = "job_fair_policy", name = "company_limit")
    private Integer companyLimit;
    @Column(table = "job_fair_policy", name = "candidate_limit")
    private Integer candidateLimit;
    @Column(table = "job_fair_policy", name = "need_audit")
    private Boolean needAudit;

    public String getAddress() { return address; }
    public void setAddress(String value) { address = value; }
    public LocalDateTime getRegistrationDeadline() { return registrationDeadline; }
    public void setRegistrationDeadline(LocalDateTime value) { registrationDeadline = value; }
    public Integer getCompanyLimit() { return companyLimit; }
    public void setCompanyLimit(Integer value) { companyLimit = value; }
    public Integer getCandidateLimit() { return candidateLimit; }
    public void setCandidateLimit(Integer value) { candidateLimit = value; }
    public boolean isNeedAudit() { return Boolean.TRUE.equals(needAudit); }
    public void setNeedAudit(boolean value) { needAudit = value; }
    public boolean isRegistrationClosed() {
        var now = LocalDateTime.now();
        return "ENDED".equals(status) || !endTime.isAfter(now)
                || (registrationDeadline != null && !registrationDeadline.isAfter(now));
    }

    @Column(nullable = false, length = 32)
    private String status = "UPCOMING";

    @Column(name = "created_by", nullable = false)
    private Long createdBy = 3L;

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getTheme() { return theme; }
    public void setTheme(String theme) { this.theme = theme; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public LocalDateTime getStartTime() { return startTime; }
    public void setStartTime(LocalDateTime startTime) { this.startTime = startTime; }
    public LocalDateTime getEndTime() { return endTime; }
    public void setEndTime(LocalDateTime endTime) { this.endTime = endTime; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Long getCreatedBy() { return createdBy; }
    public void setCreatedBy(Long createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
