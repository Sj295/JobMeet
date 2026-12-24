package com.jobmeet.company;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"com.jobmeet.company", "com.jobmeet.common"})
public class RecruitCompanyServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(RecruitCompanyServiceApplication.class, args);
    }
}
