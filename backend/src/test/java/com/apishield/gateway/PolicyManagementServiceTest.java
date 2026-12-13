package com.apishield.gateway;

import com.apishield.gateway.model.ApiKey;
import com.apishield.gateway.model.IpRule;
import com.apishield.gateway.model.RateLimitPolicy;
import com.apishield.gateway.repository.*;
import com.apishield.gateway.service.ApiKeyAuthenticationService;
import com.apishield.gateway.service.DuplicateResourceException;
import com.apishield.gateway.service.PolicyManagementService;
import com.apishield.gateway.service.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PolicyManagementServiceTest {

    @Mock private RateLimitPolicyRepository policyRepo;
    @Mock private ApiKeyRepository apiKeyRepo;
    @Mock private IpRuleRepository ipRuleRepo;
    @Mock private ApiRouteRepository routeRepo;
    @Mock private SecurityEventRepository eventRepo;
    @Mock private RequestLogRepository requestLogRepo;
    @Mock private ApiKeyAuthenticationService authService;

    private PolicyManagementService service;

    @BeforeEach
    void setUp() {
        service = new PolicyManagementService(
            policyRepo, apiKeyRepo, ipRuleRepo, routeRepo, eventRepo, requestLogRepo, authService
        );
    }

    @Test
    void overviewStatsUseDatabaseCountQueriesWithout100RowCap() {
        when(requestLogRepo.countByRateDecisionIgnoreCase("ALLOW")).thenReturn(180L);
        when(eventRepo.count()).thenReturn(70L);
        when(apiKeyRepo.countByStatus("ACTIVE")).thenReturn(5L);
        when(policyRepo.countByActiveTrue()).thenReturn(3L);
        when(eventRepo.findTop50ByOrderByDetectedAtDesc()).thenReturn(List.of());
        when(requestLogRepo.findTop100ByOrderByLoggedAtDesc()).thenReturn(List.of());

        var stats = service.getOverviewStats();

        assertEquals(250L, stats.totalRequests());
        assertEquals(180L, stats.allowedRequests());
        assertEquals(70L, stats.blockedRequests());
        assertEquals(5L, stats.activeApiKeys());
        assertEquals(3L, stats.activePolicies());
    }

    @Test
    void createPolicyRejectsDuplicateNameAndInvalidAlgorithm() {
        RateLimitPolicy existing = new RateLimitPolicy();
        existing.setPolicyName("standard-catalog");
        when(policyRepo.findByPolicyName("standard-catalog")).thenReturn(Optional.of(existing));

        assertThrows(DuplicateResourceException.class, () ->
            service.createPolicy("standard-catalog", "TOKEN_BUCKET", 60, 60, 20, 5.0));

        assertThrows(IllegalArgumentException.class, () ->
            service.createPolicy("new-policy", "LEAKY_UNKNOWN", 60, 60, 20, 5.0));
    }

    @Test
    void issueAndRevokeApiKeyPersistHashAndInvalidateRedisCache() {
        UUID policyId = UUID.randomUUID();
        RateLimitPolicy policy = new RateLimitPolicy();
        policy.setPolicyId(policyId);
        policy.setPolicyName("checkout-strict");
        when(policyRepo.findById(policyId)).thenReturn(Optional.of(policy));
        when(apiKeyRepo.save(any(ApiKey.class))).thenAnswer(inv -> inv.getArgument(0));

        var issued = service.issueApiKey("Checkout Service", policyId, null);

        assertTrue(issued.rawApiKey().startsWith("asp_live_"));
        assertEquals("checkout-strict", issued.policyName());

        ArgumentCaptor<ApiKey> savedCaptor = ArgumentCaptor.forClass(ApiKey.class);
        verify(apiKeyRepo).save(savedCaptor.capture());
        ApiKey saved = savedCaptor.getValue();
        assertEquals(ApiKeyAuthenticationService.sha256Hex(issued.rawApiKey()), saved.getKeyHash());
        assertEquals("ACTIVE", saved.getStatus());

        when(apiKeyRepo.findById(saved.getKeyId())).thenReturn(Optional.of(saved));
        when(authService.invalidateCacheByHash(saved.getKeyHash())).thenReturn(Mono.empty());

        service.revokeApiKey(saved.getKeyId());

        assertEquals("REVOKED", saved.getStatus());
        verify(authService).invalidateCacheByHash(saved.getKeyHash());
    }

    @Test
    void ipRuleValidationAndMissingResourceHandling() {
        assertThrows(IllegalArgumentException.class, () ->
            service.addIpRule("999.999.1.1/40", "BLOCK", "bad cidr", null));

        assertThrows(IllegalArgumentException.class, () ->
            service.addIpRule("10.0.0.1", "DROP", "bad type", null));

        when(ipRuleRepo.save(any(IpRule.class))).thenAnswer(inv -> inv.getArgument(0));
        IpRule valid = service.addIpRule("203.0.113.0/24", "block", "scraper range", null);
        assertEquals("BLOCK", valid.getRuleType());

        UUID missingId = UUID.randomUUID();
        when(ipRuleRepo.existsById(missingId)).thenReturn(false);
        assertThrows(ResourceNotFoundException.class, () -> service.deleteIpRule(missingId));
    }

    @Test
    void createPolicyValidatesInputsAndSupportsSlidingWindow() {
        assertThrows(IllegalArgumentException.class, () ->
            service.createPolicy("   ", "TOKEN_BUCKET", 60, 60, 20, 5.0));

        assertThrows(IllegalArgumentException.class, () ->
            service.createPolicy("neg-refill", "TOKEN_BUCKET", 60, 60, 20, 0.0));

        when(policyRepo.findByPolicyName("strict-auth")).thenReturn(Optional.empty());
        when(policyRepo.save(any(RateLimitPolicy.class))).thenAnswer(inv -> inv.getArgument(0));

        RateLimitPolicy created = service.createPolicy("strict-auth", "sliding_window", 15, 60, 15, 1.0);
        assertEquals("SLIDING_WINDOW", created.getAlgorithm());
        assertTrue(created.isActive());
    }

    @Test
    void cidrValidationAndMissingPolicyOrKeyThrowExpectedExceptions() {
        assertThrows(IllegalArgumentException.class, () ->
            service.addIpRule("   ", "BLOCK", "blank", null));

        assertThrows(IllegalArgumentException.class, () ->
            service.addIpRule("2001:db8::/129", "BLOCK", "bad v6 prefix", null));

        when(ipRuleRepo.save(any(IpRule.class))).thenAnswer(inv -> inv.getArgument(0));
        IpRule ipv6 = service.addIpRule("2001:db8::/32", "allow", "v6 allowlist", null);
        assertEquals("ALLOW", ipv6.getRuleType());

        UUID missingPolicy = UUID.randomUUID();
        when(policyRepo.findById(missingPolicy)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () ->
            service.issueApiKey("Client", missingPolicy, null));

        UUID missingKey = UUID.randomUUID();
        when(apiKeyRepo.findById(missingKey)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () ->
            service.revokeApiKey(missingKey));
    }
}
