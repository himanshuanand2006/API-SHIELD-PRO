package com.apishield.gateway.controller;

import com.apishield.gateway.model.*;
import com.apishield.gateway.service.PolicyManagementService;
import com.apishield.gateway.service.PolicyManagementService.IssuedKeyResponse;
import com.apishield.gateway.service.PolicyManagementService.OverviewStats;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminControlPlaneController {

    private final PolicyManagementService service;
    private final ReactiveStringRedisTemplate redisTemplate;

    public AdminControlPlaneController(PolicyManagementService service,
                                       ReactiveStringRedisTemplate redisTemplate) {
        this.service = service;
        this.redisTemplate = redisTemplate;
    }

    @GetMapping("/auth/verify")
    public Map<String, Object> verifyAuth() {
        return Map.of("authenticated", true, "role", "ADMIN");
    }

    @PostMapping("/reset-demo")
    public Mono<Map<String, Object>> resetDemoState() {
        ScanOptions options = ScanOptions.scanOptions()
            .match("apishield:*")
            .count(200)
            .build();
        return redisTemplate.scan(options)
            .filter(key -> key.startsWith("apishield:ipblock:")
                || key.startsWith("apishield:authfail:")
                || key.startsWith("apishield:rl:"))
            .collectList()
            .flatMap(keys -> keys.isEmpty()
                ? Mono.just(0L)
                : redisTemplate.delete(keys.toArray(String[]::new)))
            .map(deleted -> Map.of("reset", true, "clearedKeys", deleted));
    }

    @GetMapping("/overview")
    public Map<String, Object> getOverview() {
        OverviewStats stats = service.getOverviewStats();
        return Map.of(
            "totalRequests", stats.totalRequests(),
            "allowedRequests", stats.allowedRequests(),
            "blockedRequests", stats.blockedRequests(),
            "activeApiKeys", stats.activeApiKeys(),
            "activePolicies", stats.activePolicies(),
            "recentEvents", stats.recentEvents(),
            "recentLogs", stats.recentLogs()
        );
    }

    @GetMapping("/policies")
    public List<RateLimitPolicy> listPolicies() {
        return service.listPolicies();
    }

    @PostMapping("/policies")
    @ResponseStatus(HttpStatus.CREATED)
    public RateLimitPolicy createPolicy(@Valid @RequestBody CreatePolicyRequest req) {
        return service.createPolicy(
            req.policyName(), req.algorithm(), req.maxRequests(),
            req.windowSeconds(), req.burstCapacity(), req.refillRate());
    }

    @GetMapping("/keys")
    public List<Map<String, Object>> listKeys() {
        return service.listApiKeys().stream()
            .map(k -> Map.<String, Object>of(
                "keyId", k.getKeyId(),
                "keyPrefix", k.getKeyPrefix(),
                "clientName", k.getClientName(),
                "policyName", k.getPolicy().getPolicyName(),
                "status", k.getStatus(),
                "createdAt", k.getCreatedAt()
            ))
            .toList();
    }

    @PostMapping("/keys")
    @ResponseStatus(HttpStatus.CREATED)
    public IssuedKeyResponse issueKey(@Valid @RequestBody IssueKeyRequest req) {
        return service.issueApiKey(req.clientName(), req.policyId(), req.expiresAt());
    }

    @DeleteMapping("/keys/{keyId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeKey(@PathVariable UUID keyId) {
        service.revokeApiKey(keyId);
    }

    @GetMapping("/ip-rules")
    public List<IpRule> listIpRules() {
        return service.listIpRules();
    }

    @PostMapping("/ip-rules")
    @ResponseStatus(HttpStatus.CREATED)
    public IpRule addIpRule(@Valid @RequestBody CreateIpRuleRequest req) {
        return service.addIpRule(req.cidrOrIp(), req.ruleType(), req.reason(), req.expiresAt());
    }

    @DeleteMapping("/ip-rules/{ruleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteIpRule(@PathVariable UUID ruleId) {
        service.deleteIpRule(ruleId);
    }

    @GetMapping("/routes")
    public List<ApiRoute> listRoutes() {
        return service.listRoutes();
    }

    @GetMapping("/events")
    public List<SecurityEvent> listEvents() {
        return service.recentSecurityEvents();
    }

    public record CreatePolicyRequest(
        @NotBlank String policyName,
        @NotBlank String algorithm,
        @Min(1) int maxRequests,
        @Min(1) int windowSeconds,
        @Min(1) int burstCapacity,
        @DecimalMin("0.1") double refillRate
    ) {}

    public record IssueKeyRequest(
        @NotBlank String clientName,
        @NotNull UUID policyId,
        Instant expiresAt
    ) {}

    public record CreateIpRuleRequest(
        @NotBlank String cidrOrIp,
        @NotBlank String ruleType,
        String reason,
        Instant expiresAt
    ) {}
}
