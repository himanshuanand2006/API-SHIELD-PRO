package com.apishield.gateway.controller;

import com.apishield.gateway.model.*;
import com.apishield.gateway.service.PolicyManagementService;
import com.apishield.gateway.service.PolicyManagementService.IssuedKeyResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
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

    @PostMapping("/reset-demo")
    public Mono<Map<String, Object>> resetDemoState() {
        return redisTemplate.keys("apishield:*")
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
        List<RequestLog> logs = service.recentRequestLogs();
        List<SecurityEvent> events = service.recentSecurityEvents();
        long allowed = logs.stream().filter(l -> "ALLOW".equalsIgnoreCase(l.getRateDecision())).count();
        long blocked = events.size();
        long activeKeys = service.listApiKeys().stream().filter(k -> "ACTIVE".equalsIgnoreCase(k.getStatus())).count();
        return Map.of(
            "totalRequests", logs.size() + blocked,
            "allowedRequests", allowed,
            "blockedRequests", blocked,
            "activeApiKeys", activeKeys,
            "activePolicies", service.listPolicies().size(),
            "recentEvents", events,
            "recentLogs", logs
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
        @Min(1) double refillRate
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
