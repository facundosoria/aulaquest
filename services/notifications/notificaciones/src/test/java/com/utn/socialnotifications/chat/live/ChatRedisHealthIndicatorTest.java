package com.utn.socialnotifications.chat.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

class ChatRedisHealthIndicatorTest {

    private StringRedisTemplate redis;

    private ChatRedisHealthIndicator indicator;

    @BeforeEach
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        indicator = new ChatRedisHealthIndicator(redis);
    }

    @Test
    void aPongKeepsTheComponentUp() {
        when(redis.execute(any(RedisCallback.class))).thenReturn("PONG");

        assertEquals(Status.UP, indicator.health().getStatus());
    }

    @Test
    void aConnectionFailureIsDegraded() {
        when(redis.execute(any(RedisCallback.class)))
                .thenThrow(new RedisConnectionFailureException("down"));

        Health health = indicator.health();

        assertEquals("DEGRADED", health.getStatus().getCode());
        assertEquals("unavailable", health.getDetails().get("redis"));
    }

    @Test
    void aTimeoutIsDegraded() {
        when(redis.execute(any(RedisCallback.class))).thenThrow(new QueryTimeoutException("slow"));

        assertEquals("DEGRADED", indicator.health().getStatus().getCode());
    }
}
