package com.apishield.gateway.service;

import com.apishield.gateway.model.RateLimitResult;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class RedisRateLimiterService {

    private final ReactiveStringRedisTemplate redisTemplate;
    private final RedisScript<List> tokenBucketScript;
    private final RedisScript<List> slidingWindowScript;

    public RedisRateLimiterService(ReactiveStringRedisTemplate redisTemplate) throws IOException {
        this.redisTemplate = redisTemplate;
        this.tokenBucketScript = RedisScript.of(loadScript("lua/token_bucket.lua"), List.class);
        this.slidingWindowScript = RedisScript.of(loadScript("lua/sliding_window.lua"), List.class);
    }

    private String loadScript(String path) throws IOException {
        ClassPathResource res = new ClassPathResource(path);
        return new String(res.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    public Mono<RateLimitResult> evaluate(String scope, String algorithm,
                                          int maxRequests, int windowSeconds,
                                          int burstCapacity, double refillRate) {
        if ("SLIDING_WINDOW".equalsIgnoreCase(algorithm)) {
            return evaluateSlidingWindow(scope, maxRequests, windowSeconds);
        }
        return evaluateTokenBucket(scope, burstCapacity, refillRate, 1);
    }

    public Mono<RateLimitResult> evaluateTokenBucket(String clientScope, int capacity,
                                                     double refillRate, int requestedTokens) {
        String redisKey = "apishield:rl:tb:" + clientScope;
        long nowMillis = Instant.now().toEpochMilli();
        List<String> keys = List.of(redisKey);
        List<String> args = List.of(
            String.valueOf(capacity),
            String.valueOf(refillRate),
            String.valueOf(nowMillis),
            String.valueOf(requestedTokens)
        );
        return executeAndMap(tokenBucketScript, keys, args);
    }

    public Mono<RateLimitResult> evaluateSlidingWindow(String clientScope, int maxRequests,
                                                       int windowSeconds) {
        String redisKey = "apishield:rl:sw:" + clientScope;
        long nowMillis = Instant.now().toEpochMilli();
        long windowMs = windowSeconds * 1000L;
        String uniqueMember = nowMillis + "-" + UUID.randomUUID();
        List<String> keys = List.of(redisKey);
        List<String> args = List.of(
            String.valueOf(maxRequests),
            String.valueOf(windowMs),
            String.valueOf(nowMillis),
            uniqueMember
        );
        return executeAndMap(slidingWindowScript, keys, args);
    }

    private Mono<RateLimitResult> executeAndMap(RedisScript<List> script,
                                                List<String> keys,
                                                List<String> args) {
        return redisTemplate.execute(script, keys, args)
            .next()
            .map(res -> {
                long allowedFlag = ((Number) res.get(0)).longValue();
                long remaining = ((Number) res.get(1)).longValue();
                long retryAfter = ((Number) res.get(2)).longValue();
                return new RateLimitResult(allowedFlag == 1L, remaining, retryAfter);
            });
    }
}
