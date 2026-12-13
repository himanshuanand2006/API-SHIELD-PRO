package com.apishield.gateway.filter;

import com.apishield.gateway.model.ApiKeyDetails;
import com.apishield.gateway.model.RateLimitResult;
import com.apishield.gateway.service.ApiKeyAuthenticationService;
import com.apishield.gateway.service.IpRestrictionService;
import com.apishield.gateway.service.RedisRateLimiterService;
import com.apishield.gateway.service.SecurityEventPublisher;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import java.nio.charset.StandardCharsets;

@Component
public class IpAndSecurityGlobalFilter implements GlobalFilter, Ordered {

    private static final String API_KEY_HEADER = "X-API-Key";
    private final IpRestrictionService ipService;
    private final ApiKeyAuthenticationService authService;
    private final RedisRateLimiterService rateLimiter;
    private final SecurityEventPublisher eventPublisher;

    public IpAndSecurityGlobalFilter(
            IpRestrictionService ipService,
            ApiKeyAuthenticationService authService,
            RedisRateLimiterService rateLimiter,
            SecurityEventPublisher eventPublisher) {
        this.ipService = ipService;
        this.authService = authService;
        this.rateLimiter = rateLimiter;
        this.eventPublisher = eventPublisher;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();
        // CORS preflight, control plane, and actuator health endpoints bypass consumer API-key gateway throttling
        if (HttpMethod.OPTIONS.equals(request.getMethod())
                || path.startsWith("/api/v1/admin")
                || path.startsWith("/actuator")) {
            return chain.filter(exchange);
        }

        long startMs = System.currentTimeMillis();
        String clientIp = extractClientIp(request);
        String method = request.getMethod().name();
        String rawKey = request.getHeaders().getFirst(API_KEY_HEADER);

        return ipService.isBlocked(clientIp)
            .flatMap(blocked -> {
                if (Boolean.TRUE.equals(blocked)) {
                    eventPublisher.publishSecurityEvent(
                        null, null, clientIp, method, path, "IP_BLOCKED", 403, "ip-restriction");
                    return writeJsonError(exchange, HttpStatus.FORBIDDEN,
                        "Access denied by IP restriction policy.");
                }
                return authenticateAndLimit(exchange, chain, clientIp, method, path, rawKey, startMs);
            });
    }

    private Mono<Void> authenticateAndLimit(ServerWebExchange exchange, GatewayFilterChain chain,
                                            String clientIp, String method, String path,
                                            String rawKey, long startMs) {
        return authService.validateApiKey(rawKey, clientIp)
            .flatMap(authOpt -> {
                if (authOpt.isEmpty()) {
                    eventPublisher.publishSecurityEvent(
                        null, null, clientIp, method, path, "INVALID_API_KEY", 401, "api-key-auth");
                    return writeJsonError(exchange, HttpStatus.UNAUTHORIZED,
                        "Missing, expired, or invalid API key.");
                }
                ApiKeyDetails details = authOpt.get();
                String bucketScope = details.keyPrefix() + ":" + path;
                return rateLimiter.evaluate(
                        bucketScope,
                        details.algorithm(),
                        details.maxRequests(),
                        details.windowSeconds(),
                        details.burstCapacity(),
                        details.refillRate())
                    .flatMap(result -> handleRateDecision(
                        exchange, chain, details, clientIp, method, path, result, startMs));
            });
    }

    private Mono<Void> handleRateDecision(ServerWebExchange exchange, GatewayFilterChain chain,
                                          ApiKeyDetails details, String clientIp, String method,
                                          String path, RateLimitResult result, long startMs) {
        ServerHttpResponse response = exchange.getResponse();
        response.getHeaders().add("X-RateLimit-Remaining", String.valueOf(result.remainingTokens()));
        if (!result.allowed()) {
            response.getHeaders().add("Retry-After", String.valueOf(result.retryAfterSeconds()));
            eventPublisher.publishSecurityEvent(
                details.keyId(), null, clientIp, method, path,
                "RATE_LIMIT_EXCEEDED", 429, details.algorithm());
            eventPublisher.publishRequestLog(
                details.keyId(), null, clientIp, method, 429,
                (int) (System.currentTimeMillis() - startMs), "BLOCK");
            return writeJsonError(exchange, HttpStatus.TOO_MANY_REQUESTS,
                "Rate limit exceeded. Retry after " + result.retryAfterSeconds() + "s.");
        }

        return chain.filter(exchange).doFinally(sig -> {
            int code = response.getStatusCode() != null ? response.getStatusCode().value() : 200;
            eventPublisher.publishRequestLog(
                details.keyId(), null, clientIp, method, code,
                (int) (System.currentTimeMillis() - startMs), "ALLOW");
        });
    }

    public String extractClientIp(ServerHttpRequest request) {
        String forwarded = request.getHeaders().getFirst("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        var addr = request.getRemoteAddress();
        return (addr != null) ? addr.getAddress().getHostAddress() : "127.0.0.1";
    }

    private Mono<Void> writeJsonError(ServerWebExchange exchange, HttpStatus status, String message) {
        ServerHttpResponse res = exchange.getResponse();
        res.setStatusCode(status);
        res.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String json = "{\"status\":" + status.value() + ",\"error\":\"" + message + "\"}";
        DataBuffer buf = res.bufferFactory().wrap(json.getBytes(StandardCharsets.UTF_8));
        return res.writeWith(Mono.just(buf));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
