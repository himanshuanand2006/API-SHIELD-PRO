package com.apishield.local;

import com.apishield.local.GatewayModels.*;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class SecurityEngine {

    private static final SecureRandom RANDOM = new SecureRandom();
    private final int bruteForceThreshold;
    private final Duration tempBanDuration;

    public final List<Policy> policies = new CopyOnWriteArrayList<>();
    public final List<ApiKeyRecord> apiKeys = new CopyOnWriteArrayList<>();
    public final Map<String, ApiKeyRecord> keyByHash = new ConcurrentHashMap<>();
    public final List<IpRule> ipRules = new CopyOnWriteArrayList<>();
    public final Map<String, Instant> tempIpBans = new ConcurrentHashMap<>();
    public final Map<String, AuthFailureTracker> authFailures = new ConcurrentHashMap<>();
    public final Deque<SecurityEvent> securityEvents = new ConcurrentLinkedDeque<>();
    public final Deque<RequestLogEntry> requestLogs = new ConcurrentLinkedDeque<>();

    public final AtomicLong totalAllowed = new AtomicLong(0);
    public final AtomicLong totalBlocked = new AtomicLong(0);

    private final AtomicLong eventIdSeq = new AtomicLong(1);
    private final AtomicLong logIdSeq = new AtomicLong(1);

    public static class DuplicateException extends IllegalStateException {
        public DuplicateException(String message) { super(message); }
    }

    public static class NotFoundException extends IllegalStateException {
        public NotFoundException(String message) { super(message); }
    }

    private static class AuthFailureTracker {
        final AtomicInteger count = new AtomicInteger(0);
        volatile Instant windowStart = Instant.now();
    }

    public SecurityEngine(int bruteForceThreshold, Duration tempBanDuration) {
        this.bruteForceThreshold = bruteForceThreshold;
        this.tempBanDuration = tempBanDuration;
    }

    public Policy createPolicy(String name, Algorithm algorithm, int maxRequests,
                               int windowSeconds, int burstCapacity, double refillRate) {
        String cleanName = name == null ? "" : name.trim();
        if (cleanName.isEmpty()) {
            throw new IllegalArgumentException("Policy name must not be blank.");
        }
        if (algorithm == null) {
            throw new IllegalArgumentException("Algorithm must be TOKEN_BUCKET or SLIDING_WINDOW.");
        }
        if (maxRequests <= 0 || windowSeconds <= 0 || burstCapacity <= 0 || refillRate <= 0) {
            throw new IllegalArgumentException("Rate-limit thresholds and refill rate must be positive.");
        }
        boolean exists = policies.stream().anyMatch(p -> p.policyName.equalsIgnoreCase(cleanName));
        if (exists) {
            throw new DuplicateException("Rate-limit policy '" + cleanName + "' already exists.");
        }
        Policy p = new Policy(cleanName, algorithm, maxRequests, windowSeconds, burstCapacity, refillRate);
        policies.add(p);
        return p;
    }

    public String issueFixedDemoKey(String rawKey, String clientName, Policy policy) {
        String hash = sha256Hex(rawKey);
        String prefix = rawKey.substring(0, Math.min(14, rawKey.length()));
        ApiKeyRecord rec = new ApiKeyRecord(prefix, hash, clientName, policy, null);
        apiKeys.add(rec);
        keyByHash.put(hash, rec);
        return rawKey;
    }

    public Map.Entry<ApiKeyRecord, String> issueApiKey(String clientName, Policy policy, Instant expiresAt) {
        String cleanClient = clientName == null ? "" : clientName.trim();
        if (cleanClient.isEmpty()) {
            throw new IllegalArgumentException("Client name must not be blank.");
        }
        if (policy == null) {
            throw new NotFoundException("Rate-limit policy not found.");
        }
        byte[] buf = new byte[24];
        RANDOM.nextBytes(buf);
        String raw = "asp_live_" + Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
        String hash = sha256Hex(raw);
        String prefix = raw.substring(0, 14);
        ApiKeyRecord rec = new ApiKeyRecord(prefix, hash, cleanClient, policy, expiresAt);
        apiKeys.add(rec);
        keyByHash.put(hash, rec);
        return Map.entry(rec, raw);
    }

    public boolean revokeApiKey(String keyId) {
        for (ApiKeyRecord rec : apiKeys) {
            if (rec.keyId.equals(keyId)) {
                rec.status = "REVOKED";
                return true;
            }
        }
        return false;
    }

    public IpRule addIpRule(String cidrOrIp, String ruleType, String reason, Instant expiresAt) {
        String cleanCidr = validateCidrOrIp(cidrOrIp);
        String normalizedType = ruleType == null ? "" : ruleType.trim().toUpperCase();
        if (!"ALLOW".equals(normalizedType) && !"BLOCK".equals(normalizedType)) {
            throw new IllegalArgumentException("Rule type must be ALLOW or BLOCK.");
        }
        IpRule r = new IpRule(cleanCidr, normalizedType, reason == null ? "" : reason.trim(), expiresAt);
        ipRules.add(r);
        return r;
    }

    public static String validateCidrOrIp(String cidrOrIp) {
        String clean = cidrOrIp == null ? "" : cidrOrIp.trim();
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("IP address or CIDR range must not be blank.");
        }
        String[] parts = clean.split("/", -1);
        if (parts.length > 2) {
            throw new IllegalArgumentException("Invalid IP or CIDR notation.");
        }
        String host = parts[0].trim();
        if (host.isEmpty()) {
            throw new IllegalArgumentException("Invalid IP address.");
        }
        try {
            InetAddress addr = InetAddress.getByName(host);
            if (parts.length == 2) {
                int prefix = Integer.parseInt(parts[1].trim());
                int maxPrefix = addr.getAddress().length * 8;
                if (prefix < 0 || prefix > maxPrefix) {
                    throw new IllegalArgumentException("CIDR prefix must be between 0 and " + maxPrefix + ".");
                }
            }
            return clean;
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid IP address or CIDR notation.");
        }
    }

    public boolean deleteIpRule(String ruleId) {
        return ipRules.removeIf(r -> r.ruleId.equals(ruleId));
    }

    public boolean isIpBlocked(String clientIp, Instant now) {
        Instant banUntil = tempIpBans.get(clientIp);
        if (banUntil != null) {
            if (banUntil.isAfter(now)) return true;
            tempIpBans.remove(clientIp);
        }
        boolean allowed = false;
        boolean blocked = false;
        for (IpRule rule : ipRules) {
            if (rule.expiresAt != null && rule.expiresAt.isBefore(now)) continue;
            if (matchesCidrOrIp(clientIp, rule.cidrOrIp)) {
                if ("ALLOW".equalsIgnoreCase(rule.ruleType)) allowed = true;
                else if ("BLOCK".equalsIgnoreCase(rule.ruleType)) blocked = true;
            }
        }
        return !allowed && blocked;
    }

    public Optional<ApiKeyRecord> validateApiKey(String rawKey, String clientIp, Instant now) {
        if (rawKey != null && !rawKey.isBlank()) {
            String hash = sha256Hex(rawKey.trim());
            ApiKeyRecord rec = keyByHash.get(hash);
            if (rec != null && rec.isUsable(now) && rec.policy.active) {
                return Optional.of(rec);
            }
        }
        recordAuthFailure(clientIp, now);
        return Optional.empty();
    }

    private void recordAuthFailure(String clientIp, Instant now) {
        AuthFailureTracker tracker = authFailures.computeIfAbsent(clientIp, k -> new AuthFailureTracker());
        synchronized (tracker) {
            if (Duration.between(tracker.windowStart, now).toMinutes() >= 5) {
                tracker.windowStart = now;
                tracker.count.set(0);
            }
            int c = tracker.count.incrementAndGet();
            if (c >= bruteForceThreshold) {
                tempIpBans.put(clientIp, now.plus(tempBanDuration));
                recordSecurityEvent(clientIp, "AUTH", "/gateway", "BRUTE_FORCE_SUSPECT", 401, "auto-ban");
            }
        }
    }

    public void recordSecurityEvent(String clientIp, String method, String path,
                                    String eventType, int statusCode, String rule) {
        securityEvents.addFirst(new SecurityEvent(
            eventIdSeq.getAndIncrement(), clientIp, method, path,
            eventType, statusCode, rule, Instant.now().toString()
        ));
        while (securityEvents.size() > 200) securityEvents.pollLast();
    }

    public void recordRequestLog(String clientIp, String method, String path,
                                 int statusCode, long latencyMs, String decision) {
        if ("ALLOW".equalsIgnoreCase(decision)) {
            totalAllowed.incrementAndGet();
        } else {
            totalBlocked.incrementAndGet();
        }
        requestLogs.addFirst(new RequestLogEntry(
            logIdSeq.getAndIncrement(), clientIp, method, path,
            statusCode, latencyMs, decision, Instant.now().toString()
        ));
        while (requestLogs.size() > 300) requestLogs.pollLast();
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean matchesCidrOrIp(String clientIp, String pattern) {
        if (clientIp == null || pattern == null) return false;
        String p = pattern.trim();
        if (!p.contains("/")) return clientIp.trim().equalsIgnoreCase(p);
        try {
            String[] parts = p.split("/");
            byte[] target = InetAddress.getByName(clientIp.trim()).getAddress();
            byte[] net = InetAddress.getByName(parts[0].trim()).getAddress();
            if (target.length != net.length) return false;
            int prefix = Integer.parseInt(parts[1].trim());
            if (prefix < 0 || prefix > target.length * 8) return false;
            int full = prefix / 8;
            int rem = prefix % 8;
            for (int i = 0; i < full; i++) {
                if (target[i] != net[i]) return false;
            }
            if (rem > 0 && full < target.length) {
                int mask = (0xFF << (8 - rem)) & 0xFF;
                return (target[full] & mask) == (net[full] & mask);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
