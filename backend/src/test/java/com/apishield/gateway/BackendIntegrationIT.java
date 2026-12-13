package com.apishield.gateway;

import com.apishield.gateway.repository.ApiKeyRepository;
import com.apishield.gateway.repository.ApiRouteRepository;
import com.apishield.gateway.repository.IpRuleRepository;
import com.apishield.gateway.repository.RateLimitPolicyRepository;
import com.apishield.gateway.service.ApiKeyAuthenticationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Full-stack integration test suite (Maven Failsafe: *IT.java).
 * Connects to PostgreSQL (isolated test database) + Redis (isolated database index)
 * + Mock Upstream to verify persistence, Flyway, Lua scripts, gateway routing, and CORS.
 */
@SpringBootTest(
    classes = ApiShieldProApplication.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "apishield.admin-token=it-secret-admin-token",
        "apishield.brute-force-threshold=4",
        "apishield.temp-ban-minutes=5",
        "apishield.demo-seed.enabled=false"
    }
)
@AutoConfigureWebTestClient(timeout = "PT15S")
class BackendIntegrationIT {

    private static final String ADMIN_TOKEN = "it-secret-admin-token";

    @LocalServerPort
    private int port;

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private RateLimitPolicyRepository policyRepo;

    @Autowired
    private ApiRouteRepository routeRepo;

    @Autowired
    private ApiKeyRepository apiKeyRepo;

    @Autowired
    private IpRuleRepository ipRuleRepo;

    @Autowired
    private ReactiveStringRedisTemplate redisTemplate;

    @BeforeEach
    void cleanRedisTransientAndCache() {
        StepVerifier.create(
            redisTemplate.getConnectionFactory()
                .getReactiveConnection()
                .serverCommands()
                .flushDb()
        ).expectNext("OK").verifyComplete();
    }

    @Test
    void flywayMigrationsSeedPoliciesAndAllFourGatewayRoutes() {
        assertTrue(policyRepo.findByPolicyName("standard-catalog").isPresent());
        assertTrue(policyRepo.findByPolicyName("checkout-strict").isPresent());

        var routePaths = routeRepo.findAll().stream()
            .map(r -> r.getPathPattern())
            .toList();
        assertTrue(routePaths.contains("/api/products/**"));
        assertTrue(routePaths.contains("/api/orders/**"));
        assertTrue(routePaths.contains("/api/payments/**"));
        assertTrue(routePaths.contains("/api/auth/**"));
    }

    @Test
    void redisPingAndLuaTokenBucketAndSlidingWindowEnforceLimits() {
        StepVerifier.create(
            redisTemplate.getConnectionFactory().getReactiveConnection().ping()
        ).expectNext("PONG").verifyComplete();

        String tbName = "it-tb-" + UUID.randomUUID().toString().substring(0, 8);
        String tbBody = String.format(
            "{\"policyName\":\"%s\",\"algorithm\":\"TOKEN_BUCKET\",\"maxRequests\":10,\"windowSeconds\":60,\"burstCapacity\":2,\"refillRate\":0.1}",
            tbName
        );
        Map<?, ?> tbPolicy = webTestClient.post().uri("/api/v1/admin/policies")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(tbBody)
            .exchange()
            .expectStatus().isCreated()
            .expectBody(Map.class)
            .returnResult()
            .getResponseBody();
        assertNotNull(tbPolicy);
        String tbPolicyId = String.valueOf(tbPolicy.get("policyId"));

        Map<?, ?> tbKey = webTestClient.post().uri("/api/v1/admin/keys")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"clientName\":\"IT-TB-Client\",\"policyId\":\"" + tbPolicyId + "\"}")
            .exchange()
            .expectStatus().isCreated()
            .expectBody(Map.class)
            .returnResult()
            .getResponseBody();
        assertNotNull(tbKey);
        String tbRawKey = String.valueOf(tbKey.get("rawApiKey"));
        String tbKeyId = String.valueOf(tbKey.get("keyId"));

        // Burst capacity is 2: first two pass via gateway -> upstream-mock, third is rate-limited (429)
        for (int i = 0; i < 2; i++) {
            webTestClient.get().uri("/api/products")
                .header("X-API-Key", tbRawKey)
                .header("X-Forwarded-For", "198.51.100.11")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().exists("X-RateLimit-Remaining");
        }

        webTestClient.get().uri("/api/products")
            .header("X-API-Key", tbRawKey)
            .header("X-Forwarded-For", "198.51.100.11")
            .exchange()
            .expectStatus().isEqualTo(429)
            .expectHeader().exists("Retry-After")
            .expectHeader().valueEquals("X-RateLimit-Remaining", "0");

        // Sliding Window policy test against /api/auth route
        String swName = "it-sw-" + UUID.randomUUID().toString().substring(0, 8);
        String swBody = String.format(
            "{\"policyName\":\"%s\",\"algorithm\":\"SLIDING_WINDOW\",\"maxRequests\":2,\"windowSeconds\":60,\"burstCapacity\":2,\"refillRate\":1.0}",
            swName
        );
        Map<?, ?> swPolicy = webTestClient.post().uri("/api/v1/admin/policies")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(swBody)
            .exchange()
            .expectStatus().isCreated()
            .expectBody(Map.class)
            .returnResult()
            .getResponseBody();
        String swPolicyId = String.valueOf(swPolicy.get("policyId"));

        Map<?, ?> swKey = webTestClient.post().uri("/api/v1/admin/keys")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"clientName\":\"IT-SW-Client\",\"policyId\":\"" + swPolicyId + "\"}")
            .exchange()
            .expectStatus().isCreated()
            .expectBody(Map.class)
            .returnResult()
            .getResponseBody();
        String swRawKey = String.valueOf(swKey.get("rawApiKey"));
        String swKeyId = String.valueOf(swKey.get("keyId"));

        for (int i = 0; i < 2; i++) {
            webTestClient.get().uri("/api/auth")
                .header("X-API-Key", swRawKey)
                .header("X-Forwarded-For", "198.51.100.12")
                .exchange()
                .expectStatus().isOk();
        }
        webTestClient.get().uri("/api/auth")
            .header("X-API-Key", swRawKey)
            .header("X-Forwarded-For", "198.51.100.12")
            .exchange()
            .expectStatus().isEqualTo(429);

        // Clean up test keys and policies
        webTestClient.delete().uri("/api/v1/admin/keys/" + tbKeyId)
            .header("X-Admin-Token", ADMIN_TOKEN)
            .exchange().expectStatus().isNoContent();
        webTestClient.delete().uri("/api/v1/admin/keys/" + swKeyId)
            .header("X-Admin-Token", ADMIN_TOKEN)
            .exchange().expectStatus().isNoContent();
        assertTrue(apiKeyRepo.findById(UUID.fromString(tbKeyId))
            .map(k -> "REVOKED".equals(k.getStatus())).orElse(false));
    }

    @Test
    void apiKeyRevocationImmediatelyInvalidatesRedisCacheAndRejectsRequests() {
        var policy = policyRepo.findByPolicyName("standard-catalog").orElseThrow();

        Map<?, ?> keyRes = webTestClient.post().uri("/api/v1/admin/keys")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"clientName\":\"Cache-Invalidation-Test\",\"policyId\":\"" + policy.getPolicyId() + "\"}")
            .exchange()
            .expectStatus().isCreated()
            .expectBody(Map.class)
            .returnResult()
            .getResponseBody();
        assertNotNull(keyRes);
        String rawKey = String.valueOf(keyRes.get("rawApiKey"));
        String keyId = String.valueOf(keyRes.get("keyId"));
        String cacheKey = "apishield:key:" + ApiKeyAuthenticationService.sha256Hex(rawKey);

        // Populate Redis cache via real request
        webTestClient.get().uri("/api/orders")
            .header("X-API-Key", rawKey)
            .header("X-Forwarded-For", "198.51.100.21")
            .exchange()
            .expectStatus().isOk();

        StepVerifier.create(redisTemplate.hasKey(cacheKey))
            .expectNext(true)
            .verifyComplete();

        // Revoke key -> must delete cache entry and reject subsequent call
        webTestClient.delete().uri("/api/v1/admin/keys/" + keyId)
            .header("X-Admin-Token", ADMIN_TOKEN)
            .exchange()
            .expectStatus().isNoContent();

        StepVerifier.create(redisTemplate.hasKey(cacheKey))
            .expectNext(false)
            .verifyComplete();

        webTestClient.get().uri("/api/orders")
            .header("X-API-Key", rawKey)
            .header("X-Forwarded-For", "198.51.100.21")
            .exchange()
            .expectStatus().isUnauthorized();
    }

    @Test
    void bruteForceBanAndIpRulePersistenceAndResetDemoCleanup() {
        String bruteIp = "198.51.100.33";
        // brute-force-threshold=4 -> 4 invalid probes trigger Redis temp ban -> 5th returns 403
        for (int i = 0; i < 4; i++) {
            webTestClient.get().uri("/api/products")
                .header("X-API-Key", "invalid_probe_" + i)
                .header("X-Forwarded-For", bruteIp)
                .exchange()
                .expectStatus().isUnauthorized();
        }
        webTestClient.get().uri("/api/products")
            .header("X-API-Key", "invalid_probe_after_ban")
            .header("X-Forwarded-For", bruteIp)
            .exchange()
            .expectStatus().isForbidden();

        // Preserve a cached valid key entry across reset-demo
        String preservedKeyCache = "apishield:key:it-preserved-entry";
        StepVerifier.create(
            redisTemplate.opsForValue().set(preservedKeyCache, "dummy", Duration.ofMinutes(2))
        ).expectNext(true).verifyComplete();

        // reset-demo must clear ipblock + authfail + rl keys without wiping key cache
        webTestClient.post().uri("/api/v1/admin/reset-demo")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.reset").isEqualTo(true);

        StepVerifier.create(redisTemplate.hasKey("apishield:ipblock:" + bruteIp))
            .expectNext(false)
            .verifyComplete();
        StepVerifier.create(redisTemplate.hasKey("apishield:authfail:" + bruteIp))
            .expectNext(false)
            .verifyComplete();
        StepVerifier.create(redisTemplate.hasKey(preservedKeyCache))
            .expectNext(true)
            .verifyComplete();

        // Persistent IP rule + delete lifecycle
        Map<?, ?> ruleRes = webTestClient.post().uri("/api/v1/admin/ip-rules")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"cidrOrIp\":\"203.0.113.44\",\"ruleType\":\"BLOCK\",\"reason\":\"IT block test\"}")
            .exchange()
            .expectStatus().isCreated()
            .expectBody(Map.class)
            .returnResult()
            .getResponseBody();
        assertNotNull(ruleRes);
        UUID ruleId = UUID.fromString(String.valueOf(ruleRes.get("ruleId")));
        assertTrue(ipRuleRepo.existsById(ruleId));

        webTestClient.get().uri("/api/products")
            .header("X-Forwarded-For", "203.0.113.44")
            .exchange()
            .expectStatus().isForbidden();

        webTestClient.delete().uri("/api/v1/admin/ip-rules/" + ruleId)
            .header("X-Admin-Token", ADMIN_TOKEN)
            .exchange()
            .expectStatus().isNoContent();
        assertFalse(ipRuleRepo.existsById(ruleId));
    }

    @Test
    void corsPreflightAllowsVercelOriginWithoutAuthAndExposesHeaders() {
        WebTestClient liveClient = WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + port)
            .build();

        liveClient.options().uri("/api/products")
            .header("Origin", "https://api-shield-pro-iota.vercel.app")
            .header("Access-Control-Request-Method", "GET")
            .header("Access-Control-Request-Headers", "X-API-Key")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals("Access-Control-Allow-Origin", "https://api-shield-pro-iota.vercel.app");

        liveClient.get().uri("/api/v1/admin/overview")
            .header("Origin", "https://api-shield-pro-iota.vercel.app")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals("Access-Control-Allow-Origin", "https://api-shield-pro-iota.vercel.app")
            .expectHeader().value("Access-Control-Expose-Headers", val -> {
                assertTrue(val.contains("X-RateLimit-Remaining"));
                assertTrue(val.contains("Retry-After"));
            });
    }
}
