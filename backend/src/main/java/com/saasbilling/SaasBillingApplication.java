package com.saasbilling;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class SaasBillingApplication {

    public static void main(String[] args) {
        SpringApplication.run(SaasBillingApplication.class, args);
    }
}
