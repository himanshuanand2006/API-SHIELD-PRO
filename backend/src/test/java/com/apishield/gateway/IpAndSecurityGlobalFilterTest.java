package com.apishield.gateway;

import com.apishield.gateway.filter.IpAndSecurityGlobalFilter;
import com.apishield.gateway.model.ApiKeyDetails;
import com.apishield.gateway.model.RateLimitResult;
import com.apishield.gateway.service.ApiKeyAuthenticationService;
import com.apishield.gateway.service.IpRestrictionService;
import com.apishield.gateway.service.RedisRateLimiterService;
import com.apishield.gateway.service.SecurityEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IpAndSecurityGlobalFilterTest {

    @Mock
    private IpRestrictionService ipService;

    @Mock
    private ApiKeyAuthenticationService authService;

    @Mock
    private RedisRateLimiterService rateLimiter;

    @Mock
    private SecurityEventPublisher eventPublisher;

    @Mock
    private GatewayFilterChain chain;

    private IpAndSecurityGlobalFilter filter;

    @BeforeEach
    void setUp() {
        filter = new IpAndSecurityGlobalFilter(ipService, authService, rateLimiter, eventPublisher);
    }

    @Test
    void blockedIpReturns403WithoutCallingAuthOrUpstream() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/products")
                .header("X-Forwarded-For", "203.0.113.99")
                .build()
        );
        when(ipService.isBlocked("203.0.113.99")).thenReturn(Mono.just(true));

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        verifyNoInteractions(authService, rateLimiter, chain);
    }

    @Test
    void rateLimitExceededReturns429WithRetryAfterHeader() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/orders")
                .header("X-Forwarded-For", "192.0.2.15")
                .header("X-API-Key", "asp_live_valid")
                .build()
        );
        ApiKeyDetails details = new ApiKeyDetails(
            UUID.randomUUID(), "asp_live_val", "Checkout App",
            "TOKEN_BUCKET", 10, 60, 10, 1.0, true, null
        );

        when(ipService.isBlocked("192.0.2.15")).thenReturn(Mono.just(false));
        when(authService.validateApiKey("asp_live_valid", "192.0.2.15")).thenReturn(Mono.just(Optional.of(details)));
        when(rateLimiter.evaluate(anyString(), eq("TOKEN_BUCKET"), eq(10), eq(60), eq(10), eq(1.0)))
            .thenReturn(Mono.just(new RateLimitResult(false, 0, 4)));

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, exchange.getResponse().getStatusCode());
        assertEquals("4", exchange.getResponse().getHeaders().getFirst("Retry-After"));
        assertEquals("0", exchange.getResponse().getHeaders().getFirst("X-RateLimit-Remaining"));
        verifyNoInteractions(chain);
    }

    @Test
    void validRequestForwardsUpstreamWithRemainingHeader() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/products")
                .header("X-Forwarded-For", "192.0.2.20")
                .header("X-API-Key", "asp_live_valid")
                .build()
        );
        ApiKeyDetails details = new ApiKeyDetails(
            UUID.randomUUID(), "asp_live_val", "Web Store",
            "TOKEN_BUCKET", 60, 60, 20, 5.0, true, null
        );

        when(ipService.isBlocked("192.0.2.20")).thenReturn(Mono.just(false));
        when(authService.validateApiKey("asp_live_valid", "192.0.2.20")).thenReturn(Mono.just(Optional.of(details)));
        when(rateLimiter.evaluate(anyString(), eq("TOKEN_BUCKET"), eq(60), eq(60), eq(20), eq(5.0)))
            .thenReturn(Mono.just(new RateLimitResult(true, 19, 0)));
        when(chain.filter(exchange)).thenReturn(Mono.empty());

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertEquals("19", exchange.getResponse().getHeaders().getFirst("X-RateLimit-Remaining"));
        verify(chain).filter(exchange);
    }

    @Test
    void missingApiKeyReturns401Unauthorized() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/products")
                .header("X-Forwarded-For", "192.0.2.30")
                .build()
        );
        when(ipService.isBlocked("192.0.2.30")).thenReturn(Mono.just(false));
        when(authService.validateApiKey(null, "192.0.2.30")).thenReturn(Mono.just(Optional.empty()));

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        verifyNoInteractions(rateLimiter, chain);
    }

    @Test
    void optionsPreflightBypassesApiKeyAuthentication() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.options("/api/products")
                .header("Origin", "https://api-shield-pro-iota.vercel.app")
                .build()
        );
        when(chain.filter(exchange)).thenReturn(Mono.empty());

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        verify(chain).filter(exchange);
        verifyNoInteractions(ipService, authService, rateLimiter);
    }
}
