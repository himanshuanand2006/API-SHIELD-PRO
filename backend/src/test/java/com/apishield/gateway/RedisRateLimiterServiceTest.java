package com.apishield.gateway;

import com.apishield.gateway.service.RedisRateLimiterService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RedisRateLimiterServiceTest {

    @Mock
    private ReactiveStringRedisTemplate redisTemplate;

    private RedisRateLimiterService service;

    @BeforeEach
    void setUp() throws IOException {
        service = new RedisRateLimiterService(redisTemplate);
    }

    @Test
    @SuppressWarnings("unchecked")
    void evaluateTokenBucketUsesTbPrefixAndMapsAllowedResult() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyList()))
            .thenReturn(Flux.just(List.of(1L, 19L, 0L)));

        StepVerifier.create(service.evaluate("asp_live_abc:/api/products", "TOKEN_BUCKET", 60, 60, 20, 5.0))
            .assertNext(res -> {
                assertTrue(res.allowed());
                assertEquals(19L, res.remainingTokens());
                assertEquals(0L, res.retryAfterSeconds());
            })
            .verifyComplete();

        ArgumentCaptor<List<String>> keysCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<List<String>> argsCaptor = ArgumentCaptor.forClass(List.class);
        verify(redisTemplate).execute(any(RedisScript.class), keysCaptor.capture(), argsCaptor.capture());

        assertEquals(List.of("apishield:rl:tb:asp_live_abc:/api/products"), keysCaptor.getValue());
        assertEquals("20", argsCaptor.getValue().get(0));
        assertEquals("5.0", argsCaptor.getValue().get(1));
        assertEquals("1", argsCaptor.getValue().get(3));
    }

    @Test
    @SuppressWarnings("unchecked")
    void evaluateSlidingWindowUsesSwPrefixAndMapsDeniedResult() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyList()))
            .thenReturn(Flux.just(List.of(0L, 0L, 14L)));

        StepVerifier.create(service.evaluate("asp_live_abc:/api/orders", "SLIDING_WINDOW", 10, 60, 10, 1.0))
            .assertNext(res -> {
                assertFalse(res.allowed());
                assertEquals(0L, res.remainingTokens());
                assertEquals(14L, res.retryAfterSeconds());
            })
            .verifyComplete();

        ArgumentCaptor<List<String>> keysCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<List<String>> argsCaptor = ArgumentCaptor.forClass(List.class);
        verify(redisTemplate).execute(any(RedisScript.class), keysCaptor.capture(), argsCaptor.capture());

        assertEquals(List.of("apishield:rl:sw:asp_live_abc:/api/orders"), keysCaptor.getValue());
        assertEquals("10", argsCaptor.getValue().get(0));
        assertEquals("60000", argsCaptor.getValue().get(1));
    }
}
