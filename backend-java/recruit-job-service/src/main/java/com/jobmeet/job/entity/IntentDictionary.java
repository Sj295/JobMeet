package com.jobmeet.job.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "intent_dictionary")
public class IntentDictionary {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "dict_type", nullable = false, length = 32)
    private String dictType;

    @Column(name = "canonical_term", nullable = false, length = 64)
    private String canonicalTerm;

    @Column(name = "synonyms_json", nullable = false, columnDefinition = "JSON")
    private String synonymsJson;

    @Column(nullable = false)
    private Double weight = 1.0;

    @Column(nullable = false)
    private Integer enabled = 1;

    @Transient
    private Boolean syncedRedis;
    public Boolean getSyncedRedis() { return syncedRedis; }
    public void setSyncedRedis(Boolean value) { syncedRedis = value; }

    @Column(name = "updated_at")
    private LocalDateTime updatedAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getDictType() { return dictType; }
    public void setDictType(String dictType) { this.dictType = dictType; }
    public String getCanonicalTerm() { return canonicalTerm; }
    public void setCanonicalTerm(String canonicalTerm) { this.canonicalTerm = canonicalTerm; }
    public String getSynonymsJson() { return synonymsJson; }
    public void setSynonymsJson(String synonymsJson) { this.synonymsJson = synonymsJson; }
    public Double getWeight() { return weight; }
    public void setWeight(Double weight) { this.weight = weight; }
    public Integer getEnabled() { return enabled; }
    public void setEnabled(Integer enabled) { this.enabled = enabled; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
