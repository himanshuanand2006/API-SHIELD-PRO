package com.apishield.gateway.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "api_route")
public class ApiRoute {
    @Id
    @Column(name = "route_id")
    private UUID routeId;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "policy_id", nullable = false)
    private RateLimitPolicy policy;

    @Column(name = "route_name", nullable = false, unique = true, length = 80)
    private String routeName;

    @Column(name = "path_pattern", nullable = false, length = 200)
    private String pathPattern;

    @Column(name = "target_uri", nullable = false, length = 255)
    private String targetUri;

    @Column(name = "require_api_key", nullable = false)
    private boolean requireApiKey = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public UUID getRouteId() { return routeId; }
    public void setRouteId(UUID routeId) { this.routeId = routeId; }
    public RateLimitPolicy getPolicy() { return policy; }
    public void setPolicy(RateLimitPolicy policy) { this.policy = policy; }
    public String getRouteName() { return routeName; }
    public void setRouteName(String routeName) { this.routeName = routeName; }
    public String getPathPattern() { return pathPattern; }
    public void setPathPattern(String pathPattern) { this.pathPattern = pathPattern; }
    public String getTargetUri() { return targetUri; }
    public void setTargetUri(String targetUri) { this.targetUri = targetUri; }
    public boolean isRequireApiKey() { return requireApiKey; }
    public void setRequireApiKey(boolean requireApiKey) { this.requireApiKey = requireApiKey; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
