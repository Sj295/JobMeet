package com.jobmeet.interview;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"com.jobmeet.interview", "com.jobmeet.common"})
public class RecruitInterviewServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(RecruitInterviewServiceApplication.class, args);
    }
}
