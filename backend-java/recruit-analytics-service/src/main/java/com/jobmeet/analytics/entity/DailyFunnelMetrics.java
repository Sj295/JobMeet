package com.jobmeet.analytics.entity;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(name = "daily_funnel_metrics")
public class DailyFunnelMetrics {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "metric_date", nullable = false)
    private LocalDate metricDate;

    @Column(name = "company_id", nullable = false)
    private Long companyId = 0L;

    @Column(name = "job_views", nullable = false)
    private Integer jobViews = 0;

    @Column(name = "applications_count", nullable = false)
    private Integer applicationsCount = 0;

    @Column(name = "screened_count", nullable = false)
    private Integer screenedCount = 0;

    @Column(name = "interviews_count", nullable = false)
    private Integer interviewsCount = 0;

    @Column(name = "offers_count", nullable = false)
    private Integer offersCount = 0;

    @Column(name = "hired_count", nullable = false)
    private Integer hiredCount = 0;

    @Column(name = "avg_match_score", nullable = false)
    private Double avgMatchScore = 0.0;

    @Column(name = "ai_calls_total", nullable = false)
    private Integer aiCallsTotal = 0;

    @Column(name = "ai_fallback_count", nullable = false)
    private Integer aiFallbackCount = 0;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public LocalDate getMetricDate() { return metricDate; }
    public void setMetricDate(LocalDate metricDate) { this.metricDate = metricDate; }
    public Long getCompanyId() { return companyId; }
    public void setCompanyId(Long companyId) { this.companyId = companyId; }
    public Integer getJobViews() { return jobViews; }
    public void setJobViews(Integer jobViews) { this.jobViews = jobViews; }
    public Integer getApplicationsCount() { return applicationsCount; }
    public void setApplicationsCount(Integer applicationsCount) { this.applicationsCount = applicationsCount; }
    public Integer getScreenedCount() { return screenedCount; }
    public void setScreenedCount(Integer screenedCount) { this.screenedCount = screenedCount; }
    public Integer getInterviewsCount() { return interviewsCount; }
    public void setInterviewsCount(Integer interviewsCount) { this.interviewsCount = interviewsCount; }
    public Integer getOffersCount() { return offersCount; }
    public void setOffersCount(Integer offersCount) { this.offersCount = offersCount; }
    public Integer getHiredCount() { return hiredCount; }
    public void setHiredCount(Integer hiredCount) { this.hiredCount = hiredCount; }
    public Double getAvgMatchScore() { return avgMatchScore; }
    public void setAvgMatchScore(Double avgMatchScore) { this.avgMatchScore = avgMatchScore; }
    public Integer getAiCallsTotal() { return aiCallsTotal; }
    public void setAiCallsTotal(Integer aiCallsTotal) { this.aiCallsTotal = aiCallsTotal; }
    public Integer getAiFallbackCount() { return aiFallbackCount; }
    public void setAiFallbackCount(Integer aiFallbackCount) { this.aiFallbackCount = aiFallbackCount; }
}
