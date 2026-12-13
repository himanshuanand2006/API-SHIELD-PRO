package com.apishield.gateway.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "rate_limit_policy")
public class RateLimitPolicy {
    @Id
    @Column(name = "policy_id")
    private UUID policyId;

    @Column(name = "policy_name", nullable = false, unique = true, length = 80)
    private String policyName;

    @Column(name = "algorithm", nullable = false, length = 32)
    private String algorithm;

    @Column(name = "max_requests", nullable = false)
    private int maxRequests;

    @Column(name = "window_seconds", nullable = false)
    private int windowSeconds;

    @Column(name = "burst_capacity", nullable = false)
    private int burstCapacity;

    @Column(name = "refill_rate", nullable = false)
    private double refillRate;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public UUID getPolicyId() { return policyId; }
    public void setPolicyId(UUID policyId) { this.policyId = policyId; }
    public String getPolicyName() { return policyName; }
    public void setPolicyName(String policyName) { this.policyName = policyName; }
    public String getAlgorithm() { return algorithm; }
    public void setAlgorithm(String algorithm) { this.algorithm = algorithm; }
    public int getMaxRequests() { return maxRequests; }
    public void setMaxRequests(int maxRequests) { this.maxRequests = maxRequests; }
    public int getWindowSeconds() { return windowSeconds; }
    public void setWindowSeconds(int windowSeconds) { this.windowSeconds = windowSeconds; }
    public int getBurstCapacity() { return burstCapacity; }
    public void setBurstCapacity(int burstCapacity) { this.burstCapacity = burstCapacity; }
    public double getRefillRate() { return refillRate; }
    public void setRefillRate(double refillRate) { this.refillRate = refillRate; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
