package com.jobmeet.application;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"com.jobmeet.application", "com.jobmeet.common"})
public class RecruitApplicationServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(RecruitApplicationServiceApplication.class, args);
    }
}
