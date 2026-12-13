package com.apishield.local;

import com.apishield.local.GatewayModels.Algorithm;
import com.apishield.local.GatewayModels.Policy;
import com.apishield.local.GatewayModels.RateDecision;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

public class RateLimiterEngine {

    private static class BucketState {
        double tokens;
        long lastTsMs;

        BucketState(double tokens, long lastTsMs) {
            this.tokens = tokens;
            this.lastTsMs = lastTsMs;
        }
    }

    private final ConcurrentHashMap<String, BucketState> buckets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Deque<Long>> windows = new ConcurrentHashMap<>();

    public void resetAll() {
        buckets.clear();
        windows.clear();
    }

    public RateDecision evaluate(String scope, Policy policy, long nowMillis) {
        if (policy.algorithm == Algorithm.SLIDING_WINDOW) {
            return evaluateSlidingWindow(scope, policy.maxRequests, policy.windowSeconds, nowMillis);
        }
        return evaluateTokenBucket(scope, policy.burstCapacity, policy.refillRate, 1, nowMillis);
    }

    public RateDecision evaluateTokenBucket(String scope, int capacity, double refillRate,
                                            int requested, long nowMillis) {
        BucketState state = buckets.computeIfAbsent(scope, k -> new BucketState(capacity, nowMillis));
        synchronized (state) {
            double elapsedSec = Math.max(0.0, (nowMillis - state.lastTsMs) / 1000.0);
            state.tokens = Math.min(capacity, state.tokens + elapsedSec * refillRate);
            state.lastTsMs = nowMillis;

            if (state.tokens >= requested) {
                state.tokens -= requested;
                return new RateDecision(true, (long) Math.floor(state.tokens), 0);
            } else {
                double deficit = requested - state.tokens;
                long retryAfter = Math.max(1L, (long) Math.ceil(deficit / refillRate));
                return new RateDecision(false, 0, retryAfter);
            }
        }
    }

    public RateDecision evaluateSlidingWindow(String scope, int maxRequests, int windowSeconds,
                                              long nowMillis) {
        long windowMs = windowSeconds * 1000L;
        Deque<Long> q = windows.computeIfAbsent(scope, k -> new ArrayDeque<>());
        synchronized (q) {
            long cutoff = nowMillis - windowMs;
            while (!q.isEmpty() && q.peekFirst() <= cutoff) {
                q.pollFirst();
            }
            if (q.size() < maxRequests) {
                q.addLast(nowMillis);
                long remaining = maxRequests - q.size();
                return new RateDecision(true, remaining, 0);
            } else {
                long oldest = q.peekFirst();
                long waitMs = Math.max(1000L, (oldest + windowMs) - nowMillis);
                long retryAfter = (long) Math.ceil(waitMs / 1000.0);
                return new RateDecision(false, 0, retryAfter);
            }
        }
    }
}
