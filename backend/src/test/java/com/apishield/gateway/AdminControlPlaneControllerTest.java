package com.apishield.gateway;

import com.apishield.gateway.config.SecurityConfig;
import com.apishield.gateway.controller.AdminControlPlaneController;
import com.apishield.gateway.controller.GlobalExceptionHandler;
import com.apishield.gateway.service.DuplicateResourceException;
import com.apishield.gateway.service.PolicyManagementService;
import com.apishield.gateway.service.PolicyManagementService.OverviewStats;
import org.springframework.dao.DataIntegrityViolationException;
import com.apishield.gateway.service.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.WebFluxTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@WebFluxTest(controllers = AdminControlPlaneController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
    "apishield.admin-token=controller-test-token"
})
class AdminControlPlaneControllerTest {

    private static final String ADMIN_TOKEN = "controller-test-token";

    @Autowired
    private WebTestClient webTestClient;

    @MockBean
    private PolicyManagementService service;

    @MockBean
    private ReactiveStringRedisTemplate redisTemplate;

    @Test
    void overviewReturnsAccurateDatabaseCounts() {
        when(service.getOverviewStats()).thenReturn(
            new OverviewStats(312L, 240L, 72L, 4L, 2L, List.of(), List.of())
        );

        webTestClient.get().uri("/api/v1/admin/overview")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.totalRequests").isEqualTo(312)
            .jsonPath("$.allowedRequests").isEqualTo(240)
            .jsonPath("$.blockedRequests").isEqualTo(72)
            .jsonPath("$.activeApiKeys").isEqualTo(4)
            .jsonPath("$.activePolicies").isEqualTo(2);
    }

    @Test
    void duplicatePolicyReturns409AndInvalidValidationReturns400() {
        when(service.createPolicy("standard-catalog", "TOKEN_BUCKET", 60, 60, 20, 5.0))
            .thenThrow(new DuplicateResourceException("Rate-limit policy 'standard-catalog' already exists."));

        webTestClient.post().uri("/api/v1/admin/policies")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"policyName\":\"standard-catalog\",\"algorithm\":\"TOKEN_BUCKET\",\"maxRequests\":60,\"windowSeconds\":60,\"burstCapacity\":20,\"refillRate\":5}")
            .exchange()
            .expectStatus().isEqualTo(409)
            .expectBody()
            .jsonPath("$.status").isEqualTo(409);

        webTestClient.post().uri("/api/v1/admin/policies")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"policyName\":\"\",\"algorithm\":\"TOKEN_BUCKET\",\"maxRequests\":0,\"windowSeconds\":60,\"burstCapacity\":10,\"refillRate\":1}")
            .exchange()
            .expectStatus().isBadRequest()
            .expectBody()
            .jsonPath("$.status").isEqualTo(400);
    }

    @Test
    void missingResourceReturns404() {
        UUID missingKeyId = UUID.randomUUID();
        doThrow(new ResourceNotFoundException("API key not found: " + missingKeyId))
            .when(service).revokeApiKey(missingKeyId);

        webTestClient.delete().uri("/api/v1/admin/keys/" + missingKeyId)
            .header("X-Admin-Token", ADMIN_TOKEN)
            .exchange()
            .expectStatus().isNotFound()
            .expectBody()
            .jsonPath("$.status").isEqualTo(404);
    }

    @Test
    void resetDemoScansAndDeletesOnlyTransientKeys() {
        when(redisTemplate.scan(any(ScanOptions.class))).thenReturn(Flux.just(
            "apishield:ipblock:1.2.3.4",
            "apishield:authfail:1.2.3.4",
            "apishield:rl:tb:asp_live_demo:/api/products",
            "apishield:key:should-stay-cached"
        ));
        when(redisTemplate.delete(
            "apishield:ipblock:1.2.3.4",
            "apishield:authfail:1.2.3.4",
            "apishield:rl:tb:asp_live_demo:/api/products"
        )).thenReturn(Mono.just(3L));

        webTestClient.post().uri("/api/v1/admin/reset-demo")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.reset").isEqualTo(true)
            .jsonPath("$.clearedKeys").isEqualTo(3);

        verify(redisTemplate, never()).keys(anyString());
    }

    @Test
    void globalExceptionHandlerMapsMalformedInputIllegalArgumentAndDataIntegrity() {
        webTestClient.post().uri("/api/v1/admin/policies")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{not-valid-json")
            .exchange()
            .expectStatus().isBadRequest()
            .expectBody()
            .jsonPath("$.status").isEqualTo(400);

        when(service.addIpRule("bad-cidr", "BLOCK", "test", null))
            .thenThrow(new IllegalArgumentException("Invalid IP address or CIDR notation."));

        webTestClient.post().uri("/api/v1/admin/ip-rules")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"cidrOrIp\":\"bad-cidr\",\"ruleType\":\"BLOCK\",\"reason\":\"test\"}")
            .exchange()
            .expectStatus().isBadRequest()
            .expectBody()
            .jsonPath("$.status").isEqualTo(400)
            .jsonPath("$.error").isEqualTo("Invalid IP address or CIDR notation.");

        when(service.createPolicy("conflict-db", "TOKEN_BUCKET", 60, 60, 20, 5.0))
            .thenThrow(new DataIntegrityViolationException("duplicate key value violates unique constraint"));

        webTestClient.post().uri("/api/v1/admin/policies")
            .header("X-Admin-Token", ADMIN_TOKEN)
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"policyName\":\"conflict-db\",\"algorithm\":\"TOKEN_BUCKET\",\"maxRequests\":60,\"windowSeconds\":60,\"burstCapacity\":20,\"refillRate\":5}")
            .exchange()
            .expectStatus().isEqualTo(409)
            .expectBody()
            .jsonPath("$.status").isEqualTo(409)
            .jsonPath("$.error").isEqualTo("Resource conflicts with an existing record.");
    }
}
