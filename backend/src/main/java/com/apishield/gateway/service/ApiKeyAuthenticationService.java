package com.apishield.gateway.service;

import com.apishield.gateway.model.ApiKey;
import com.apishield.gateway.model.ApiKeyDetails;
import com.apishield.gateway.model.RateLimitPolicy;
import com.apishield.gateway.repository.ApiKeyRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

@Service
public class ApiKeyAuthenticationService {

    private final ReactiveStringRedisTemplate redisTemplate;
    private final ApiKeyRepository apiKeyRepository;
    private final IpRestrictionService ipRestrictionService;
    private final int bruteForceThreshold;
    private final int tempBanMinutes;

    public ApiKeyAuthenticationService(
            ReactiveStringRedisTemplate redisTemplate,
            ApiKeyRepository apiKeyRepository,
            IpRestrictionService ipRestrictionService,
            @Value("${apishield.brute-force-threshold:10}") int bruteForceThreshold,
            @Value("${apishield.temp-ban-minutes:15}") int tempBanMinutes) {
        this.redisTemplate = redisTemplate;
        this.apiKeyRepository = apiKeyRepository;
        this.ipRestrictionService = ipRestrictionService;
        this.bruteForceThreshold = bruteForceThreshold;
        this.tempBanMinutes = tempBanMinutes;
    }

    public Mono<Optional<ApiKeyDetails>> validateApiKey(String rawKey, String clientIp) {
        if (rawKey == null || rawKey.isBlank()) {
            return recordFailureAndEmpty(clientIp);
        }
        String hash = sha256Hex(rawKey.trim());
        String cacheKey = "apishield:key:" + hash;

        return redisTemplate.opsForValue().get(cacheKey)
            .flatMap(raw -> Mono.justOrEmpty(ApiKeyDetails.deserialize(raw)))
            .switchIfEmpty(Mono.defer(() -> lookupAndCacheFromDb(hash, cacheKey)))
            .filter(details -> details.active() && !details.isExpired(Instant.now()))
            .map(Optional::of)
            .switchIfEmpty(Mono.defer(() -> recordFailureAndEmpty(clientIp)));
    }

    public Mono<Void> invalidateCacheByHash(String keyHash) {
        return redisTemplate.delete("apishield:key:" + keyHash).then();
    }

    private Mono<ApiKeyDetails> lookupAndCacheFromDb(String hash, String cacheKey) {
        return Mono.fromCallable(() -> apiKeyRepository.findByKeyHash(hash))
            .subscribeOn(Schedulers.boundedElastic())
            .flatMap(Mono::justOrEmpty)
            .filter(k -> "ACTIVE".equalsIgnoreCase(k.getStatus()))
            .map(this::toDetails)
            .flatMap(details -> redisTemplate.opsForValue()
                .set(cacheKey, details.serialize(), Duration.ofMinutes(5))
                .thenReturn(details));
    }

    private ApiKeyDetails toDetails(ApiKey k) {
        RateLimitPolicy p = k.getPolicy();
        return new ApiKeyDetails(
            k.getKeyId(),
            k.getKeyPrefix(),
            k.getClientName(),
            p.getAlgorithm(),
            p.getMaxRequests(),
            p.getWindowSeconds(),
            p.getBurstCapacity(),
            p.getRefillRate(),
            "ACTIVE".equalsIgnoreCase(k.getStatus()) && p.isActive(),
            k.getExpiresAt()
        );
    }

    private Mono<Optional<ApiKeyDetails>> recordFailureAndEmpty(String clientIp) {
        String failKey = "apishield:authfail:" + clientIp;
        return redisTemplate.opsForValue().increment(failKey)
            .flatMap(count -> {
                Mono<Boolean> expire = (count != null && count == 1L)
                    ? redisTemplate.expire(failKey, Duration.ofMinutes(5))
                    : Mono.just(true);
                if (count != null && count >= bruteForceThreshold) {
                    return expire.then(ipRestrictionService.tempBlock(
                        clientIp, Duration.ofMinutes(tempBanMinutes)))
                        .thenReturn(Optional.empty());
                }
                return expire.thenReturn(Optional.empty());
            });
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] encoded = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(encoded);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
