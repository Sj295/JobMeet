package com.jobmeet.resume.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "candidate_resume")
public class CandidateResume {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "full_name", nullable = false, length = 64)
    private String fullName;

    @Column(name = "target_role", nullable = false, length = 128)
    private String targetRole;

    @Column(nullable = false, length = 64)
    private String city;

    @Column(name = "experience_years", nullable = false)
    private Integer experienceYears = 0;

    @Column(nullable = false, length = 64)
    private String education;

    @Column(name = "expected_salary_min")
    private Integer expectedSalaryMin = 15;

    @Column(name = "expected_salary_max")
    private Integer expectedSalaryMax = 25;

    @Column(name = "skills_json", columnDefinition = "JSON")
    private String skillsJson;

    @Column(columnDefinition = "TEXT")
    private String summary;

    @Column(name = "experiences_json", columnDefinition = "JSON")
    private String experiencesJson;

    @Column(name = "raw_text", columnDefinition = "LONGTEXT")
    private String rawText;

    @Column(name = "file_url")
    private String fileUrl;

    @Column(name = "mongo_doc_id", length = 64)
    private String mongoDocId;

    @Column(name = "ai_diagnosis_score")
    private Integer aiDiagnosisScore;

    @Column(name = "ai_diagnosis_json", columnDefinition = "JSON")
    private String aiDiagnosisJson;

    @Column(name = "is_default", nullable = false)
    private Integer isDefault = 1;

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at")
    private LocalDateTime updatedAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getTargetRole() { return targetRole; }
    public void setTargetRole(String targetRole) { this.targetRole = targetRole; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public Integer getExperienceYears() { return experienceYears; }
    public void setExperienceYears(Integer experienceYears) { this.experienceYears = experienceYears; }
    public String getEducation() { return education; }
    public void setEducation(String education) { this.education = education; }
    public Integer getExpectedSalaryMin() { return expectedSalaryMin; }
    public void setExpectedSalaryMin(Integer expectedSalaryMin) { this.expectedSalaryMin = expectedSalaryMin; }
    public Integer getExpectedSalaryMax() { return expectedSalaryMax; }
    public void setExpectedSalaryMax(Integer expectedSalaryMax) { this.expectedSalaryMax = expectedSalaryMax; }
    public String getSkillsJson() { return skillsJson; }
    public void setSkillsJson(String skillsJson) { this.skillsJson = skillsJson; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getExperiencesJson() { return experiencesJson; }
    public void setExperiencesJson(String experiencesJson) { this.experiencesJson = experiencesJson; }
    public String getRawText() { return rawText; }
    public void setRawText(String rawText) { this.rawText = rawText; }
    public String getFileUrl() { return fileUrl; }
    public void setFileUrl(String fileUrl) { this.fileUrl = fileUrl; }
    public String getMongoDocId() { return mongoDocId; }
    public void setMongoDocId(String mongoDocId) { this.mongoDocId = mongoDocId; }
    public Integer getAiDiagnosisScore() { return aiDiagnosisScore; }
    public void setAiDiagnosisScore(Integer aiDiagnosisScore) { this.aiDiagnosisScore = aiDiagnosisScore; }
    public String getAiDiagnosisJson() { return aiDiagnosisJson; }
    public void setAiDiagnosisJson(String aiDiagnosisJson) { this.aiDiagnosisJson = aiDiagnosisJson; }
    public Integer getIsDefault() { return isDefault; }
    public void setIsDefault(Integer isDefault) { this.isDefault = isDefault; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
