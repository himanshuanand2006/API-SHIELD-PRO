package com.apishield.gateway.repository;

import com.apishield.gateway.model.RateLimitPolicy;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface RateLimitPolicyRepository extends JpaRepository<RateLimitPolicy, UUID> {
    Optional<RateLimitPolicy> findByPolicyName(String policyName);
    long countByActiveTrue();
}
