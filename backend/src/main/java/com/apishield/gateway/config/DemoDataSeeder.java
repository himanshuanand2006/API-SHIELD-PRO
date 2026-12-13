package com.apishield.gateway.config;

import com.apishield.gateway.model.ApiKey;
import com.apishield.gateway.model.RateLimitPolicy;
import com.apishield.gateway.repository.ApiKeyRepository;
import com.apishield.gateway.repository.RateLimitPolicyRepository;
import com.apishield.gateway.service.ApiKeyAuthenticationService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import java.util.Optional;
import java.util.UUID;

/**
 * Seeds a demo e-commerce API key on first startup if not already present so
 * fresh Docker deployments can verify gateway protection immediately.
 */
@Component
public class DemoDataSeeder implements ApplicationRunner {

    public static final String DEMO_RAW_KEY = "asp_live_demo_ecommerce_key_2026";

    private final ApiKeyRepository apiKeyRepository;
    private final RateLimitPolicyRepository policyRepository;

    public DemoDataSeeder(ApiKeyRepository apiKeyRepository,
                          RateLimitPolicyRepository policyRepository) {
        this.apiKeyRepository = apiKeyRepository;
        this.policyRepository = policyRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        String hash = ApiKeyAuthenticationService.sha256Hex(DEMO_RAW_KEY);
        if (apiKeyRepository.findByKeyHash(hash).isPresent()) {
            return;
        }
        Optional<RateLimitPolicy> policy = policyRepository.findByPolicyName("standard-catalog");
        if (policy.isEmpty()) {
            return;
        }
        ApiKey key = new ApiKey();
        key.setKeyId(UUID.fromString("30000000-0000-0000-0000-000000000001"));
        key.setPolicy(policy.get());
        key.setKeyPrefix("asp_live_demo_");
        key.setKeyHash(hash);
        key.setClientName("Demo E-Commerce Storefront");
        key.setStatus("ACTIVE");
        apiKeyRepository.save(key);
    }
}
