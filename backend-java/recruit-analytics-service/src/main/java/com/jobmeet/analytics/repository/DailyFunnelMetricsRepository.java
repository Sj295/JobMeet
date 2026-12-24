package com.jobmeet.analytics.repository;

import com.jobmeet.analytics.entity.DailyFunnelMetrics;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DailyFunnelMetricsRepository extends JpaRepository<DailyFunnelMetrics, Long> {
    List<DailyFunnelMetrics> findByCompanyIdOrderByMetricDateAsc(Long companyId);
}
