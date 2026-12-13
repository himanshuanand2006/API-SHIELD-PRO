package com.apishield.gateway.service;

import com.apishield.gateway.model.*;
import com.apishield.gateway.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;
import java.net.InetAddress;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class PolicyManagementService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Set<String> VALID_ALGORITHMS = Set.of("TOKEN_BUCKET", "SLIDING_WINDOW");
    private static final Set<String> VALID_RULE_TYPES = Set.of("ALLOW", "BLOCK");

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

    public OverviewStats getOverviewStats() {
        long allowed = requestLogRepo.countByRateDecisionIgnoreCase("ALLOW");
        long blocked = eventRepo.count();
        long total = allowed + blocked;
        long activeKeys = apiKeyRepo.countByStatus("ACTIVE");
        long activePolicies = policyRepo.countByActiveTrue();
        return new OverviewStats(
            total,
            allowed,
            blocked,
            activeKeys,
            activePolicies,
            recentSecurityEvents(),
            recentRequestLogs()
        );
    }

    public List<RateLimitPolicy> listPolicies() { return policyRepo.findAll(); }

    @Transactional
    public RateLimitPolicy createPolicy(String name, String algorithm, int maxRequests,
                                        int windowSeconds, int burstCapacity, double refillRate) {
        String cleanName = name == null ? "" : name.trim();
        if (cleanName.isEmpty()) {
            throw new IllegalArgumentException("Policy name must not be blank.");
        }
        String normalizedAlgo = algorithm == null ? "" : algorithm.trim().toUpperCase();
        if (!VALID_ALGORITHMS.contains(normalizedAlgo)) {
            throw new IllegalArgumentException("Unsupported algorithm. Use TOKEN_BUCKET or SLIDING_WINDOW.");
        }
        if (maxRequests <= 0 || windowSeconds <= 0 || burstCapacity <= 0 || refillRate <= 0) {
            throw new IllegalArgumentException("Rate-limit thresholds and refill rate must be positive.");
        }
        if (policyRepo.findByPolicyName(cleanName).isPresent()) {
            throw new DuplicateResourceException("Rate-limit policy '" + cleanName + "' already exists.");
        }

        RateLimitPolicy p = new RateLimitPolicy();
        p.setPolicyId(UUID.randomUUID());
        p.setPolicyName(cleanName);
        p.setAlgorithm(normalizedAlgo);
        p.setMaxRequests(maxRequests);
        p.setWindowSeconds(windowSeconds);
        p.setBurstCapacity(burstCapacity);
        p.setRefillRate(refillRate);
        p.setActive(true);
        return policyRepo.save(p);
    }

    @Transactional
    public IssuedKeyResponse issueApiKey(String clientName, UUID policyId, Instant expiresAt) {
        String cleanClient = clientName == null ? "" : clientName.trim();
        if (cleanClient.isEmpty()) {
            throw new IllegalArgumentException("Client name must not be blank.");
        }
        RateLimitPolicy policy = policyRepo.findById(policyId)
            .orElseThrow(() -> new ResourceNotFoundException("Policy not found: " + policyId));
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
        entity.setClientName(cleanClient);
        entity.setStatus("ACTIVE");
        entity.setExpiresAt(expiresAt);
        apiKeyRepo.save(entity);
        return new IssuedKeyResponse(entity.getKeyId(), prefix, rawKey, cleanClient, policy.getPolicyName());
    }

    @Transactional
    public void revokeApiKey(UUID keyId) {
        ApiKey key = apiKeyRepo.findById(keyId)
            .orElseThrow(() -> new ResourceNotFoundException("API key not found: " + keyId));
        key.setStatus("REVOKED");
        apiKeyRepo.save(key);
        Mono<Void> invalidate = authService.invalidateCacheByHash(key.getKeyHash());
        if (invalidate != null) {
            invalidate.subscribe();
        }
    }

    public List<ApiKey> listApiKeys() { return apiKeyRepo.findAll(); }

    @Transactional
    public IpRule addIpRule(String cidrOrIp, String ruleType, String reason, Instant expiresAt) {
        String cleanCidr = cidrOrIp == null ? "" : cidrOrIp.trim();
        validateCidrOrIp(cleanCidr);
        String normalizedType = ruleType == null ? "" : ruleType.trim().toUpperCase();
        if (!VALID_RULE_TYPES.contains(normalizedType)) {
            throw new IllegalArgumentException("Invalid IP rule type. Use ALLOW or BLOCK.");
        }

        IpRule rule = new IpRule();
        rule.setRuleId(UUID.randomUUID());
        rule.setCidrOrIp(cleanCidr);
        rule.setRuleType(normalizedType);
        rule.setReason(reason);
        rule.setExpiresAt(expiresAt);
        return ipRuleRepo.save(rule);
    }

    @Transactional
    public void deleteIpRule(UUID ruleId) {
        if (!ipRuleRepo.existsById(ruleId)) {
            throw new ResourceNotFoundException("IP rule not found: " + ruleId);
        }
        ipRuleRepo.deleteById(ruleId);
    }

    private void validateCidrOrIp(String cidrOrIp) {
        if (cidrOrIp.isEmpty()) {
            throw new IllegalArgumentException("IP address or CIDR range must not be blank.");
        }
        String[] parts = cidrOrIp.split("/", -1);
        if (parts.length > 2) {
            throw new IllegalArgumentException("Invalid IP or CIDR notation.");
        }
        String hostPart = parts[0].trim();
        if (hostPart.isEmpty()) {
            throw new IllegalArgumentException("Invalid IP address.");
        }
        try {
            InetAddress addr = InetAddress.getByName(hostPart);
            if (parts.length == 2) {
                int prefix = Integer.parseInt(parts[1].trim());
                int maxPrefix = addr.getAddress().length * 8;
                if (prefix < 0 || prefix > maxPrefix) {
                    throw new IllegalArgumentException("CIDR prefix out of valid range.");
                }
            }
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid IP address or CIDR notation.");
        }
    }

    public List<IpRule> listIpRules() { return ipRuleRepo.findAll(); }
    public List<ApiRoute> listRoutes() { return routeRepo.findAll(); }
    public List<SecurityEvent> recentSecurityEvents() { return eventRepo.findTop50ByOrderByDetectedAtDesc(); }
    public List<RequestLog> recentRequestLogs() { return requestLogRepo.findTop100ByOrderByLoggedAtDesc(); }

    public record IssuedKeyResponse(UUID keyId, String keyPrefix, String rawApiKey,
                                    String clientName, String policyName) {}

    public record OverviewStats(long totalRequests, long allowedRequests, long blockedRequests,
                                long activeApiKeys, long activePolicies,
                                List<SecurityEvent> recentEvents, List<RequestLog> recentLogs) {}
}
