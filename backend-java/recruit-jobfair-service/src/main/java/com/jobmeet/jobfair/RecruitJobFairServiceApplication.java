package com.jobmeet.jobfair;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"com.jobmeet.jobfair", "com.jobmeet.common"})
public class RecruitJobFairServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(RecruitJobFairServiceApplication.class, args);
    }
}
