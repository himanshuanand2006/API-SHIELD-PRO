package com.apishield.gateway.service;

import com.apishield.gateway.model.*;
import com.apishield.gateway.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@Service
public class PolicyManagementService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private final RateLimitPolicyRepository policyRepo;
    private final ApiKeyRepository apiKeyRepo;
    private final IpRuleRepository ipRuleRepo;
    private final ApiRouteRepository routeRepo;
    private final SecurityEventRepository eventRepo;
    private final RequestLogRepository requestLogRepo;
    private final ApiKeyAuthenticationService authService;

    public PolicyManagementService(RateLimitPolicyRepository policyRepo,
                                   ApiKeyRepository apiKeyRepo,
                                   IpRuleRepository ipRuleRepo,
                                   ApiRouteRepository routeRepo,
                                   SecurityEventRepository eventRepo,
                                   RequestLogRepository requestLogRepo,
                                   ApiKeyAuthenticationService authService) {
        this.policyRepo = policyRepo;
        this.apiKeyRepo = apiKeyRepo;
        this.ipRuleRepo = ipRuleRepo;
        this.routeRepo = routeRepo;
        this.eventRepo = eventRepo;
        this.requestLogRepo = requestLogRepo;
        this.authService = authService;
    }

    public List<RateLimitPolicy> listPolicies() { return policyRepo.findAll(); }

    @Transactional
    public RateLimitPolicy createPolicy(String name, String algorithm, int maxRequests,
                                        int windowSeconds, int burstCapacity, double refillRate) {
        RateLimitPolicy p = new RateLimitPolicy();
        p.setPolicyId(UUID.randomUUID());
        p.setPolicyName(name);
        p.setAlgorithm(algorithm.toUpperCase());
        p.setMaxRequests(maxRequests);
        p.setWindowSeconds(windowSeconds);
        p.setBurstCapacity(burstCapacity);
        p.setRefillRate(refillRate);
        p.setActive(true);
        return policyRepo.save(p);
    }

    @Transactional
    public IssuedKeyResponse issueApiKey(String clientName, UUID policyId, Instant expiresAt) {
        RateLimitPolicy policy = policyRepo.findById(policyId)
            .orElseThrow(() -> new IllegalArgumentException("Policy not found: " + policyId));
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String rawKey = "asp_live_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String prefix = rawKey.substring(0, 14);
        String hash = ApiKeyAuthenticationService.sha256Hex(rawKey);

        ApiKey entity = new ApiKey();
        entity.setKeyId(UUID.randomUUID());
        entity.setPolicy(policy);
        entity.setKeyPrefix(prefix);
        entity.setKeyHash(hash);
        entity.setClientName(clientName);
        entity.setStatus("ACTIVE");
        entity.setExpiresAt(expiresAt);
        apiKeyRepo.save(entity);
        return new IssuedKeyResponse(entity.getKeyId(), prefix, rawKey, clientName, policy.getPolicyName());
    }

    @Transactional
    public void revokeApiKey(UUID keyId) {
        ApiKey key = apiKeyRepo.findById(keyId)
            .orElseThrow(() -> new IllegalArgumentException("Key not found: " + keyId));
        key.setStatus("REVOKED");
        apiKeyRepo.save(key);
        authService.invalidateCacheByHash(key.getKeyHash()).subscribe();
    }

    public List<ApiKey> listApiKeys() { return apiKeyRepo.findAll(); }

    @Transactional
    public IpRule addIpRule(String cidrOrIp, String ruleType, String reason, Instant expiresAt) {
        IpRule rule = new IpRule();
        rule.setRuleId(UUID.randomUUID());
        rule.setCidrOrIp(cidrOrIp.trim());
        rule.setRuleType(ruleType.toUpperCase());
        rule.setReason(reason);
        rule.setExpiresAt(expiresAt);
        return ipRuleRepo.save(rule);
    }

    @Transactional
    public void deleteIpRule(UUID ruleId) { ipRuleRepo.deleteById(ruleId); }

    public List<IpRule> listIpRules() { return ipRuleRepo.findAll(); }
    public List<ApiRoute> listRoutes() { return routeRepo.findAll(); }
    public List<SecurityEvent> recentSecurityEvents() { return eventRepo.findTop50ByOrderByDetectedAtDesc(); }
    public List<RequestLog> recentRequestLogs() { return requestLogRepo.findTop100ByOrderByLoggedAtDesc(); }

    public record IssuedKeyResponse(UUID keyId, String keyPrefix, String rawApiKey,
                                    String clientName, String policyName) {}
}
