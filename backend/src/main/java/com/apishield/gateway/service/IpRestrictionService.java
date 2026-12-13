package com.apishield.gateway.service;

import com.apishield.gateway.model.IpRule;
import com.apishield.gateway.repository.IpRuleRepository;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
public class IpRestrictionService {

    private static final String TEMP_BLOCK_PREFIX = "apishield:ipblock:";
    private final ReactiveStringRedisTemplate redisTemplate;
    private final IpRuleRepository ipRuleRepository;

    public IpRestrictionService(ReactiveStringRedisTemplate redisTemplate,
                                IpRuleRepository ipRuleRepository) {
        this.redisTemplate = redisTemplate;
        this.ipRuleRepository = ipRuleRepository;
    }

    public Mono<Boolean> isBlocked(String clientIp) {
        if (clientIp == null || clientIp.isBlank()) {
            return Mono.just(false);
        }
        return redisTemplate.hasKey(TEMP_BLOCK_PREFIX + clientIp)
            .flatMap(tempBlocked -> {
                if (Boolean.TRUE.equals(tempBlocked)) {
                    return Mono.just(true);
                }
                return checkPersistentRules(clientIp);
            });
    }

    public Mono<Void> tempBlock(String clientIp, Duration duration) {
        return redisTemplate.opsForValue()
            .set(TEMP_BLOCK_PREFIX + clientIp, "AUTO_BRUTE_FORCE", duration)
            .then();
    }

    public Mono<Void> clearTempBlock(String clientIp) {
        return redisTemplate.delete(TEMP_BLOCK_PREFIX + clientIp).then();
    }

    private Mono<Boolean> checkPersistentRules(String clientIp) {
        return Mono.fromCallable(ipRuleRepository::findAll)
            .subscribeOn(Schedulers.boundedElastic())
            .map(rules -> evaluateRules(clientIp, rules));
    }

    public boolean evaluateRules(String clientIp, List<IpRule> rules) {
        Instant now = Instant.now();
        boolean explicitlyAllowed = false;
        boolean explicitlyBlocked = false;
        for (IpRule rule : rules) {
            if (rule.getExpiresAt() != null && rule.getExpiresAt().isBefore(now)) {
                continue;
            }
            if (matchesCidrOrIp(clientIp, rule.getCidrOrIp())) {
                if ("ALLOW".equalsIgnoreCase(rule.getRuleType())) {
                    explicitlyAllowed = true;
                } else if ("BLOCK".equalsIgnoreCase(rule.getRuleType())) {
                    explicitlyBlocked = true;
                }
            }
        }
        return !explicitlyAllowed && explicitlyBlocked;
    }

    public static boolean matchesCidrOrIp(String clientIp, String pattern) {
        if (clientIp == null || pattern == null) return false;
        String trimmed = pattern.trim();
        if (!trimmed.contains("/")) {
            return clientIp.trim().equalsIgnoreCase(trimmed);
        }
        try {
            String[] parts = trimmed.split("/");
            InetAddress targetAddr = InetAddress.getByName(clientIp.trim());
            InetAddress networkAddr = InetAddress.getByName(parts[0].trim());
            byte[] targetBytes = targetAddr.getAddress();
            byte[] netBytes = networkAddr.getAddress();
            if (targetBytes.length != netBytes.length) return false;

            int prefixLen = Integer.parseInt(parts[1].trim());
            int fullBytes = prefixLen / 8;
            int remBits = prefixLen % 8;

            for (int i = 0; i < fullBytes; i++) {
                if (targetBytes[i] != netBytes[i]) return false;
            }
            if (remBits > 0 && fullBytes < targetBytes.length) {
                int mask = (0xFF << (8 - remBits)) & 0xFF;
                return (targetBytes[fullBytes] & mask) == (netBytes[fullBytes] & mask);
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
