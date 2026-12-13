package com.apishield.gateway;

import com.apishield.gateway.model.ApiKey;
import com.apishield.gateway.model.ApiKeyDetails;
import com.apishield.gateway.model.RateLimitPolicy;
import com.apishield.gateway.repository.ApiKeyRepository;
import com.apishield.gateway.service.ApiKeyAuthenticationService;
import com.apishield.gateway.service.IpRestrictionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ApiKeyAuthenticationServiceTest {

    @Mock
    private ReactiveStringRedisTemplate redisTemplate;

    @Mock
    private ReactiveValueOperations<String, String> valueOps;

    @Mock
    private ApiKeyRepository apiKeyRepository;

    @Mock
    private IpRestrictionService ipRestrictionService;

    private ApiKeyAuthenticationService service;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        service = new ApiKeyAuthenticationService(redisTemplate, apiKeyRepository, ipRestrictionService, 3, 15);
    }

    @Test
    void sha256HashIsDeterministicAnd64HexChars() {
        String h1 = ApiKeyAuthenticationService.sha256Hex("asp_live_sample_secret");
        String h2 = ApiKeyAuthenticationService.sha256Hex("asp_live_sample_secret");
        assertEquals(h1, h2);
        assertEquals(64, h1.length());
    }

    @Test
    void validKeyInRedisCacheReturnsDetailsWithoutDatabaseQuery() {
        String raw = "asp_live_test_123";
        String hash = ApiKeyAuthenticationService.sha256Hex(raw);
        ApiKeyDetails cached = new ApiKeyDetails(
            UUID.randomUUID(), "asp_live_test", "Demo Client",
            "TOKEN_BUCKET", 60, 60, 20, 5.0, true, Instant.now().plusSeconds(3600)
        );
        when(valueOps.get("apishield:key:" + hash)).thenReturn(Mono.just(cached.serialize()));

        StepVerifier.create(service.validateApiKey(raw, "127.0.0.1"))
            .assertNext(opt -> {
                assertTrue(opt.isPresent());
                assertEquals("Demo Client", opt.get().clientName());
            })
            .verifyComplete();

        verifyNoInteractions(apiKeyRepository);
    }

    @Test
    void repeatedInvalidKeysTriggerTempIpBan() {
        when(valueOps.increment("apishield:authfail:198.51.100.77")).thenReturn(Mono.just(3L));
        when(ipRestrictionService.tempBlock("198.51.100.77", Duration.ofMinutes(15))).thenReturn(Mono.empty());

        StepVerifier.create(service.validateApiKey("", "198.51.100.77"))
            .expectNext(Optional.empty())
            .verifyComplete();

        verify(ipRestrictionService).tempBlock("198.51.100.77", Duration.ofMinutes(15));
    }

    @Test
    void databaseFallbackPopulatesRedisCacheForActiveKey() {
        String raw = "asp_live_db_fallback";
        String hash = ApiKeyAuthenticationService.sha256Hex(raw);

        RateLimitPolicy policy = new RateLimitPolicy();
        policy.setPolicyId(UUID.randomUUID());
        policy.setPolicyName("standard");
        policy.setAlgorithm("TOKEN_BUCKET");
        policy.setMaxRequests(50);
        policy.setWindowSeconds(60);
        policy.setBurstCapacity(15);
        policy.setRefillRate(2.0);
        policy.setActive(true);

        ApiKey dbEntity = new ApiKey();
        dbEntity.setKeyId(UUID.randomUUID());
        dbEntity.setKeyPrefix("asp_live_db");
        dbEntity.setKeyHash(hash);
        dbEntity.setClientName("Partner Store");
        dbEntity.setStatus("ACTIVE");
        dbEntity.setPolicy(policy);

        when(valueOps.get("apishield:key:" + hash)).thenReturn(Mono.empty());
        when(apiKeyRepository.findByKeyHash(hash)).thenReturn(Optional.of(dbEntity));
        when(valueOps.set(eq("apishield:key:" + hash), anyString(), eq(Duration.ofMinutes(5))))
            .thenReturn(Mono.just(true));

        StepVerifier.create(service.validateApiKey(raw, "10.0.0.5"))
            .assertNext(opt -> {
                assertTrue(opt.isPresent());
                assertEquals("Partner Store", opt.get().clientName());
            })
            .verifyComplete();
    }
}
