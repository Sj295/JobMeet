package com.jobmeet.resume;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"com.jobmeet.resume", "com.jobmeet.common"})
public class RecruitResumeServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(RecruitResumeServiceApplication.class, args);
    }
}
