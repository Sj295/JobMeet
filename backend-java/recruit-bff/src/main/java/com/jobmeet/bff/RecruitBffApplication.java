package com.jobmeet.bff;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"com.jobmeet.bff", "com.jobmeet.common"})
public class RecruitBffApplication {
    public static void main(String[] args) {
        SpringApplication.run(RecruitBffApplication.class, args);
    }
}
