package com.apishield.gateway.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ip_rule")
public class IpRule {
    @Id
    @Column(name = "rule_id")
    private UUID ruleId;

    @Column(name = "cidr_or_ip", nullable = false, length = 64)
    private String cidrOrIp;

    @Column(name = "rule_type", nullable = false, length = 16)
    private String ruleType; // ALLOW or BLOCK

    @Column(name = "reason", length = 255)
    private String reason;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public UUID getRuleId() { return ruleId; }
    public void setRuleId(UUID ruleId) { this.ruleId = ruleId; }
    public String getCidrOrIp() { return cidrOrIp; }
    public void setCidrOrIp(String cidrOrIp) { this.cidrOrIp = cidrOrIp; }
    public String getRuleType() { return ruleType; }
    public void setRuleType(String ruleType) { this.ruleType = ruleType; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
