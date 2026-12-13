package com.apishield.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication
@EnableAsync
public class ApiShieldProApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiShieldProApplication.class, args);
    }
}
