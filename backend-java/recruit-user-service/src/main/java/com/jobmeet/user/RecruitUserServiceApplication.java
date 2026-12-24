package com.jobmeet.user;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"com.jobmeet.user", "com.jobmeet.common"})
public class RecruitUserServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(RecruitUserServiceApplication.class, args);
    }
}
