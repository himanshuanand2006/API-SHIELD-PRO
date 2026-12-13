package com.apishield.gateway.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

@RestController
public class GatewayStatusController {

    @GetMapping("/")
    public Map<String, Object> status() {
        return Map.of(
            "service", "API Shield Pro Gateway",
            "status", "UP",
            "health", "/actuator/health"
        );
    }
}
