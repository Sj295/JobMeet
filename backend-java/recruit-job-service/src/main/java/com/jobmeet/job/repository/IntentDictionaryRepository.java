package com.jobmeet.job.repository;

import com.jobmeet.job.entity.IntentDictionary;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface IntentDictionaryRepository extends JpaRepository<IntentDictionary, Long> {
    Optional<IntentDictionary> findByDictTypeAndCanonicalTerm(String dictType, String canonicalTerm);
}
