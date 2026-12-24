package com.jobmeet.company.repository;

import com.jobmeet.company.entity.Company;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CompanyRepository extends JpaRepository<Company, Long> {
    List<Company> findByAuditStatus(String auditStatus);
    List<Company> findByOwnerUserId(Long ownerUserId);
}
