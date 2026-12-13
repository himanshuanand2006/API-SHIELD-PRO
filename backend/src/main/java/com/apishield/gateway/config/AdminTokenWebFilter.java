package com.apishield.gateway.config;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/**
 * Authenticates requests to /api/v1/admin/** using the configured admin token
 * sent via X-Admin-Token or Authorization: Bearer headers.
 */
public class AdminTokenWebFilter implements WebFilter {

    public static final String ADMIN_TOKEN_HEADER = "X-Admin-Token";
    private static final String ADMIN_PREFIX = "/api/v1/admin";

    private final byte[] expectedTokenBytes;
    private final boolean tokenConfigured;

    public AdminTokenWebFilter(String configuredAdminToken) {
        String trimmed = configuredAdminToken == null ? "" : configuredAdminToken.trim();
        this.tokenConfigured = !trimmed.isEmpty();
        this.expectedTokenBytes = trimmed.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();
        if (!path.startsWith(ADMIN_PREFIX) || HttpMethod.OPTIONS.equals(request.getMethod())) {
            return chain.filter(exchange);
        }

        if (!tokenConfigured) {
            return writeUnauthorized(exchange, "Admin authentication is not configured on the server.");
        }

        String provided = extractToken(request);
        if (provided == null || !constantTimeEquals(provided)) {
            return writeUnauthorized(exchange, "Missing or invalid admin token.");
        }

        var auth = new UsernamePasswordAuthenticationToken(
            "admin",
            null,
            List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))
        );
        return chain.filter(exchange)
            .contextWrite(ReactiveSecurityContextHolder.withAuthentication(auth));
    }

    private String extractToken(ServerHttpRequest request) {
        String header = request.getHeaders().getFirst(ADMIN_TOKEN_HEADER);
        if (header != null && !header.isBlank()) {
            return header.trim();
        }
        String bearer = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (bearer != null && bearer.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String candidate = bearer.substring(7).trim();
            return candidate.isEmpty() ? null : candidate;
        }
        return null;
    }

    private boolean constantTimeEquals(String provided) {
        byte[] providedBytes = provided.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedTokenBytes, providedBytes);
    }

    private Mono<Void> writeUnauthorized(ServerWebExchange exchange, String message) {
        ServerHttpResponse res = exchange.getResponse();
        res.setStatusCode(HttpStatus.UNAUTHORIZED);
        res.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String json = "{\"status\":401,\"error\":\"" + message + "\"}";
        DataBuffer buf = res.bufferFactory().wrap(json.getBytes(StandardCharsets.UTF_8));
        return res.writeWith(Mono.just(buf));
    }
}
