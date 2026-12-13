package com.apishield.gateway;

import com.apishield.gateway.config.AdminTokenWebFilter;
import com.apishield.gateway.config.SecurityConfig;
import com.apishield.gateway.controller.AdminControlPlaneController;
import com.apishield.gateway.controller.GatewayStatusController;
import com.apishield.gateway.controller.GlobalExceptionHandler;
import com.apishield.gateway.service.PolicyManagementService;
import com.apishield.gateway.service.PolicyManagementService.OverviewStats;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.WebFluxTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@WebFluxTest(controllers = {AdminControlPlaneController.class, GatewayStatusController.class})
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
    "apishield.admin-token=unit-test-secret-admin-token"
})
class AdminAuthAndSecurityTest {

    @Autowired
    private WebTestClient webTestClient;

    @MockBean
    private PolicyManagementService policyManagementService;

    @MockBean
    private ReactiveStringRedisTemplate redisTemplate;

    @Test
    void rootStatusEndpointReturnsJsonWithoutLoginPrompt() {
        webTestClient.get().uri("/")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
            .expectBody()
            .jsonPath("$.service").isEqualTo("API Shield Pro Gateway")
            .jsonPath("$.status").isEqualTo("UP");
    }

    @Test
    void missingAdminTokenReturns401JsonAcrossAllAdminMutations() {
        webTestClient.get().uri("/api/v1/admin/auth/verify")
            .exchange()
            .expectStatus().isUnauthorized()
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
            .expectBody()
            .jsonPath("$.status").isEqualTo(401);

        webTestClient.post().uri("/api/v1/admin/policies")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"policyName\":\"x\",\"algorithm\":\"TOKEN_BUCKET\",\"maxRequests\":10,\"windowSeconds\":60,\"burstCapacity\":10,\"refillRate\":1}")
            .exchange()
            .expectStatus().isUnauthorized();

        webTestClient.post().uri("/api/v1/admin/keys")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"clientName\":\"app\",\"policyId\":\"" + UUID.randomUUID() + "\"}")
            .exchange()
            .expectStatus().isUnauthorized();

        webTestClient.delete().uri("/api/v1/admin/keys/" + UUID.randomUUID())
            .exchange()
            .expectStatus().isUnauthorized();

        webTestClient.post().uri("/api/v1/admin/ip-rules")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"cidrOrIp\":\"203.0.113.5\",\"ruleType\":\"BLOCK\"}")
            .exchange()
            .expectStatus().isUnauthorized();

        webTestClient.post().uri("/api/v1/admin/reset-demo")
            .exchange()
            .expectStatus().isUnauthorized();

        verifyNoInteractions(policyManagementService);
    }

    @Test
    void invalidAdminTokenReturns401Json() {
        webTestClient.get().uri("/api/v1/admin/auth/verify")
            .header("X-Admin-Token", "wrong-token")
            .exchange()
            .expectStatus().isUnauthorized()
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
            .expectBody()
            .jsonPath("$.status").isEqualTo(401);
    }

    @Test
    void validAdminTokenAuthenticatesAndDoesNotLeakSecret() {
        String body = new String(
            webTestClient.get().uri("/api/v1/admin/auth/verify")
                .header("X-Admin-Token", "unit-test-secret-admin-token")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.authenticated").isEqualTo(true)
                .jsonPath("$.role").isEqualTo("ADMIN")
                .returnResult()
                .getResponseBody()
        );
        assertFalse(body.contains("unit-test-secret-admin-token"));

        when(policyManagementService.getOverviewStats())
            .thenReturn(new OverviewStats(10, 8, 2, 1, 2, List.of(), List.of()));

        webTestClient.get().uri("/api/v1/admin/overview")
            .header("Authorization", "Bearer unit-test-secret-admin-token")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.totalRequests").isEqualTo(10);
    }

    @Test
    void corsPreflightAllowsVercelDomainAndExposesRateLimitHeaders() {
        webTestClient.options().uri("http://localhost:8080/api/v1/admin/overview")
            .header("Origin", "https://api-shield-pro-iota.vercel.app")
            .header("Access-Control-Request-Method", "GET")
            .header("Access-Control-Request-Headers", "X-Admin-Token")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals("Access-Control-Allow-Origin", "https://api-shield-pro-iota.vercel.app");

        webTestClient.options().uri("http://localhost:8080/api/products")
            .header("Origin", "https://api-shield-pro-iota.vercel.app")
            .header("Access-Control-Request-Method", "GET")
            .header("Access-Control-Request-Headers", "X-API-Key")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals("Access-Control-Allow-Origin", "https://api-shield-pro-iota.vercel.app");

        when(policyManagementService.getOverviewStats())
            .thenReturn(new OverviewStats(5, 4, 1, 1, 2, List.of(), List.of()));

        webTestClient.get().uri("http://localhost:8080/api/v1/admin/overview")
            .header("Origin", "https://api-shield-pro-iota.vercel.app")
            .header("X-Admin-Token", "unit-test-secret-admin-token")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals("Access-Control-Allow-Origin", "https://api-shield-pro-iota.vercel.app")
            .expectHeader().value("Access-Control-Expose-Headers", val -> {
                assertTrue(val.contains("X-RateLimit-Remaining"));
                assertTrue(val.contains("Retry-After"));
            });
    }

    @Test
    void blankConfiguredAdminTokenFailsClosed() {
        AdminTokenWebFilter filter = new AdminTokenWebFilter("");
        MockServerWebExchange exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("/api/v1/admin/overview")
                .header("X-Admin-Token", "anything")
                .build()
        );
        WebFilterChain chain = ex -> Mono.empty();

        StepVerifier.create(filter.filter(exchange, chain)).verifyComplete();

        assertEquals(401, exchange.getResponse().getStatusCode().value());
    }

    @Test
    void lengthMismatchedAndWhitespaceTokensAreRejectedWith401() {
        for (String badToken : List.of("unit-test-secret", "unit-test-secret-admin-token-extra", "   ")) {
            webTestClient.get().uri("/api/v1/admin/auth/verify")
                .header("X-Admin-Token", badToken)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.status").isEqualTo(401);
        }
    }
}
