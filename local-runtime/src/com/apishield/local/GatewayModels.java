package com.apishield.local;

import java.time.Instant;
import java.util.UUID;

public final class GatewayModels {

    private GatewayModels() {}

    public enum Algorithm { TOKEN_BUCKET, SLIDING_WINDOW }

    public static class Policy {
        public final String policyId;
        public final String policyName;
        public final Algorithm algorithm;
        public final int maxRequests;
        public final int windowSeconds;
        public final int burstCapacity;
        public final double refillRate;
        public volatile boolean active = true;

        public Policy(String policyName, Algorithm algorithm, int maxRequests,
                      int windowSeconds, int burstCapacity, double refillRate) {
            this.policyId = UUID.randomUUID().toString();
            this.policyName = policyName;
            this.algorithm = algorithm;
            this.maxRequests = maxRequests;
            this.windowSeconds = windowSeconds;
            this.burstCapacity = burstCapacity;
            this.refillRate = refillRate;
        }
    }

    public static class ApiKeyRecord {
        public final String keyId;
        public final String keyPrefix;
        public final String keyHash;
        public final String clientName;
        public final Policy policy;
        public volatile String status = "ACTIVE";
        public final Instant expiresAt;
        public final Instant createdAt = Instant.now();

        public ApiKeyRecord(String keyPrefix, String keyHash, String clientName,
                            Policy policy, Instant expiresAt) {
            this.keyId = UUID.randomUUID().toString();
            this.keyPrefix = keyPrefix;
            this.keyHash = keyHash;
            this.clientName = clientName;
            this.policy = policy;
            this.expiresAt = expiresAt;
        }

        public boolean isUsable(Instant now) {
            return "ACTIVE".equals(status) && (expiresAt == null || expiresAt.isAfter(now));
        }
    }

    public static class IpRule {
        public final String ruleId = UUID.randomUUID().toString();
        public final String cidrOrIp;
        public final String ruleType; // ALLOW or BLOCK
        public final String reason;
        public final Instant expiresAt;

        public IpRule(String cidrOrIp, String ruleType, String reason, Instant expiresAt) {
            this.cidrOrIp = cidrOrIp;
            this.ruleType = ruleType.toUpperCase();
            this.reason = reason;
            this.expiresAt = expiresAt;
        }
    }

    public record RateDecision(boolean allowed, long remaining, long retryAfterSeconds) {}

    public record SecurityEvent(
        long eventId,
        String clientIp,
        String httpMethod,
        String requestPath,
        String eventType,
        int statusCode,
        String ruleTriggered,
        String detectedAt
    ) {}

    public record RequestLogEntry(
        long logId,
        String clientIp,
        String httpMethod,
        String requestPath,
        int statusCode,
        long latencyMs,
        String rateDecision,
        String loggedAt
    ) {}
}
