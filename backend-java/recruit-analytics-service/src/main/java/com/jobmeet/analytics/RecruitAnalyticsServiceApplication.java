package com.jobmeet.analytics;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"com.jobmeet.analytics", "com.jobmeet.common"})
public class RecruitAnalyticsServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(RecruitAnalyticsServiceApplication.class, args);
    }
}
