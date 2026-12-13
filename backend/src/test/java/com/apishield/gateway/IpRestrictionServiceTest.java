package com.apishield.gateway;

import com.apishield.gateway.model.IpRule;
import com.apishield.gateway.repository.IpRuleRepository;
import com.apishield.gateway.service.IpRestrictionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IpRestrictionServiceTest {

    @Mock
    private ReactiveStringRedisTemplate redisTemplate;

    @Mock
    private IpRuleRepository ipRuleRepository;

    private IpRestrictionService service;

    @BeforeEach
    void setUp() {
        service = new IpRestrictionService(redisTemplate, ipRuleRepository);
    }

    @Test
    void matchesExactAndCidrSubnetsAccurately() {
        assertTrue(IpRestrictionService.matchesCidrOrIp("10.20.30.40", "10.20.30.40"));
        assertTrue(IpRestrictionService.matchesCidrOrIp("192.168.10.42", "192.168.10.0/24"));
        assertFalse(IpRestrictionService.matchesCidrOrIp("192.168.11.42", "192.168.10.0/24"));
    }

    @Test
    void allowRuleTakesPrecedenceOverBroadBlockRule() {
        IpRule blockSubnet = new IpRule();
        blockSubnet.setRuleId(UUID.randomUUID());
        blockSubnet.setCidrOrIp("172.16.0.0/16");
        blockSubnet.setRuleType("BLOCK");

        IpRule allowHost = new IpRule();
        allowHost.setRuleId(UUID.randomUUID());
        allowHost.setCidrOrIp("172.16.5.10");
        allowHost.setRuleType("ALLOW");

        assertFalse(service.evaluateRules("172.16.5.10", List.of(blockSubnet, allowHost)));
        assertTrue(service.evaluateRules("172.16.5.99", List.of(blockSubnet, allowHost)));
    }

    @Test
    void redisTempBlockShortCircuitsBeforeDatabase() {
        when(redisTemplate.hasKey("apishield:ipblock:203.0.113.5")).thenReturn(Mono.just(true));

        StepVerifier.create(service.isBlocked("203.0.113.5"))
            .expectNext(true)
            .verifyComplete();

        verifyNoInteractions(ipRuleRepository);
    }

    @Test
    void expiredBlockRuleIsIgnored() {
        IpRule expired = new IpRule();
        expired.setRuleId(UUID.randomUUID());
        expired.setCidrOrIp("198.51.100.8");
        expired.setRuleType("BLOCK");
        expired.setExpiresAt(Instant.now().minusSeconds(60));

        assertFalse(service.evaluateRules("198.51.100.8", List.of(expired)));
    }

    @Test
    void nonBlockedAndBlankIpsAreNotBlockedAndMalformedCidrDoesNotThrow() {
        when(redisTemplate.hasKey("apishield:ipblock:192.0.2.50")).thenReturn(Mono.just(false));
        when(ipRuleRepository.findAll()).thenReturn(List.of());

        StepVerifier.create(service.isBlocked("192.0.2.50"))
            .expectNext(false)
            .verifyComplete();

        StepVerifier.create(service.isBlocked("   "))
            .expectNext(false)
            .verifyComplete();

        assertFalse(IpRestrictionService.matchesCidrOrIp("192.0.2.50", "not-a-valid-cidr/99"));
        assertFalse(IpRestrictionService.matchesCidrOrIp(null, "10.0.0.0/8"));
    }
}
