package com.jobmeet.notification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"com.jobmeet.notification", "com.jobmeet.common"})
public class RecruitNotificationServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(RecruitNotificationServiceApplication.class, args);
    }
}
