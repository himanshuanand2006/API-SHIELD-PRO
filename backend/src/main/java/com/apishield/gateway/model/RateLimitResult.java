package com.apishield.gateway.model;

public record RateLimitResult(
    boolean allowed,
    long remainingTokens,
    long retryAfterSeconds
) {}
