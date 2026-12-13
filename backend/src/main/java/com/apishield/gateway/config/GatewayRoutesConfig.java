package com.apishield.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class GatewayRoutesConfig {

    @Value("${apishield.upstream-base-url:http://localhost:8081}")
    private String upstreamBaseUrl;

    @Bean
    public RouteLocator gatewayRoutes(RouteLocatorBuilder builder) {
        return builder.routes()
            .route("products-route", r -> r.path("/api/products/**").uri(upstreamBaseUrl))
            .route("orders-route", r -> r.path("/api/orders/**").uri(upstreamBaseUrl))
            .route("payments-route", r -> r.path("/api/payments/**").uri(upstreamBaseUrl))
            .route("auth-route", r -> r.path("/api/auth/**").uri(upstreamBaseUrl))
            .build();
    }
}
