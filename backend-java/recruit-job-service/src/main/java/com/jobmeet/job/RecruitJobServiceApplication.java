package com.jobmeet.job;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"com.jobmeet.job", "com.jobmeet.common"})
public class RecruitJobServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(RecruitJobServiceApplication.class, args);
    }
}
