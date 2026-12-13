package com.apishield.gateway.config;

import com.apishield.gateway.model.ApiKey;
import com.apishield.gateway.model.RateLimitPolicy;
import com.apishield.gateway.repository.ApiKeyRepository;
import com.apishield.gateway.repository.RateLimitPolicyRepository;
import com.apishield.gateway.service.ApiKeyAuthenticationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import java.util.Optional;
import java.util.UUID;

/**
 * Optional startup seeder that registers an initial API key only when explicitly
 * enabled and supplied via APISHIELD_DEMO_SEED_ENABLED and APISHIELD_DEMO_API_KEY.
 */
@Component
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final ApiKeyRepository apiKeyRepository;
    private final RateLimitPolicyRepository policyRepository;
    private final boolean enabled;
    private final String configuredRawKey;

    public DemoDataSeeder(
            ApiKeyRepository apiKeyRepository,
            RateLimitPolicyRepository policyRepository,
            @Value("${apishield.demo-seed.enabled:false}") boolean enabled,
            @Value("${apishield.demo-seed.api-key:}") String configuredRawKey) {
        this.apiKeyRepository = apiKeyRepository;
        this.policyRepository = policyRepository;
        this.enabled = enabled;
        this.configuredRawKey = configuredRawKey;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled || configuredRawKey == null || configuredRawKey.isBlank()) {
            return;
        }
        String trimmedKey = configuredRawKey.trim();
        if (trimmedKey.length() < 12) {
            log.warn("Skipping optional demo API key seeding because configured key is shorter than 12 characters.");
            return;
        }
        String hash = ApiKeyAuthenticationService.sha256Hex(trimmedKey);
        if (apiKeyRepository.findByKeyHash(hash).isPresent()) {
            return;
        }
        Optional<RateLimitPolicy> policy = policyRepository.findByPolicyName("standard-catalog");
        if (policy.isEmpty()) {
            return;
        }
        String prefix = trimmedKey.substring(0, Math.min(14, trimmedKey.length()));
        ApiKey key = new ApiKey();
        key.setKeyId(UUID.randomUUID());
        key.setPolicy(policy.get());
        key.setKeyPrefix(prefix);
        key.setKeyHash(hash);
        key.setClientName("Seeded Demo Client");
        key.setStatus("ACTIVE");
        apiKeyRepository.save(key);
        log.info("Seeded optional demo API key with prefix {}", prefix);
    }
}
