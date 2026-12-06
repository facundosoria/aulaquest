package com.utn.socialnotifications.notifications.cache;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.support.Organizations;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

class UnreadCountCacheServiceTest {

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);

    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> valueOperations = mock(ValueOperations.class);

    private final Duration ttl = Duration.ofHours(24);

    private final UnreadCountCacheService cache =
            new UnreadCountCacheService(redisTemplate, new UnreadCountCacheProperties(ttl));

    private final UUID userId = UUID.randomUUID();

    private final String key = "notifications:unread_count:v2:" + Organizations.ORG_A + ":" + userId;

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void getReturnsCachedValueOnHit() {
        when(valueOperations.get(key)).thenReturn("7");

        Optional<Long> result = cache.get(Organizations.ORG_A, userId);

        assertEquals(Optional.of(7L), result);
    }

    @Test
    void getReturnsEmptyOnRealMiss() {
        when(valueOperations.get(key)).thenReturn(null);

        Optional<Long> result = cache.get(Organizations.ORG_A, userId);

        assertTrue(result.isEmpty());
    }

    @Test
    void getReturnsEmptyAndSwallowsConnectionFailure() {
        when(valueOperations.get(key)).thenThrow(new RedisConnectionFailureException("down"));

        Optional<Long> result = assertDoesNotThrow(() -> cache.get(Organizations.ORG_A, userId));

        assertTrue(result.isEmpty());
    }

    @Test
    void putWritesValueWithConfiguredTtl() {
        cache.put(Organizations.ORG_A, userId, 5L);

        verify(valueOperations).set(key, "5", ttl);
    }

    @Test
    void putSwallowsQueryTimeout() {
        doThrow(new QueryTimeoutException("timeout")).when(valueOperations).set(key, "5", ttl);

        assertDoesNotThrow(() -> cache.put(Organizations.ORG_A, userId, 5L));
    }

    @Test
    void decrementInvokesFloorScriptForKey() {
        cache.decrement(Organizations.ORG_A, userId);

        verify(redisTemplate).execute(any(RedisScript.class), eq(List.of(key)));
    }

    @Test
    void decrementSwallowsConnectionFailure() {
        when(redisTemplate.execute(any(RedisScript.class), anyList()))
                .thenThrow(new RedisConnectionFailureException("down"));

        assertDoesNotThrow(() -> cache.decrement(Organizations.ORG_A, userId));
    }

    @Test
    void resetSetsCounterToZeroWithTtl() {
        cache.reset(Organizations.ORG_A, userId);

        verify(valueOperations).set(key, "0", ttl);
    }

    @Test
    void resetSwallowsQueryTimeout() {
        doThrow(new QueryTimeoutException("timeout")).when(valueOperations).set(key, "0", ttl);

        assertDoesNotThrow(() -> cache.reset(Organizations.ORG_A, userId));
    }

    @Test
    void incrementBumpsCounterAndRefreshesTtlWhenTheKeyIsPresent() {
        when(redisTemplate.execute(any(RedisScript.class), eq(List.of(key)))).thenReturn(6L);

        Optional<Long> result = cache.increment(Organizations.ORG_A, userId);

        assertEquals(Optional.of(6L), result);
        verify(redisTemplate).expire(key, ttl);
    }

    @Test
    void incrementReturnsEmptyAndSkipsTtlRefreshOnAColdCache() {
        when(redisTemplate.execute(any(RedisScript.class), eq(List.of(key)))).thenReturn(null);

        Optional<Long> result = cache.increment(Organizations.ORG_A, userId);

        assertTrue(result.isEmpty());
        verify(redisTemplate, never()).expire(key, ttl);
    }

    @Test
    void incrementSwallowsConnectionFailureWithoutRefreshingTtl() {
        when(redisTemplate.execute(any(RedisScript.class), eq(List.of(key))))
                .thenThrow(new RedisConnectionFailureException("down"));

        Optional<Long> result = assertDoesNotThrow(() -> cache.increment(Organizations.ORG_A, userId));

        assertTrue(result.isEmpty());
        verify(redisTemplate, never()).expire(key, ttl);
    }

    @Test
    void getSwallowsRedisSystemException() {
        when(valueOperations.get(key)).thenThrow(systemFailure());

        Optional<Long> result = assertDoesNotThrow(() -> cache.get(Organizations.ORG_A, userId));

        assertTrue(result.isEmpty());
        verify(redisTemplate, never()).delete(key);
    }

    @Test
    void getDropsANonNumericValueAndReturnsEmpty() {
        when(valueOperations.get(key)).thenReturn("nope");

        Optional<Long> result = assertDoesNotThrow(() -> cache.get(Organizations.ORG_A, userId));

        assertTrue(result.isEmpty());
        verify(redisTemplate).delete(key);
    }

    @Test
    void getReturnsEmptyWhenDeletingACorruptKeyAlsoFails() {
        when(valueOperations.get(key)).thenReturn("nope");
        when(redisTemplate.delete(key)).thenThrow(systemFailure());

        Optional<Long> result = assertDoesNotThrow(() -> cache.get(Organizations.ORG_A, userId));

        assertTrue(result.isEmpty());
    }

    @Test
    void putSwallowsRedisSystemException() {
        doThrow(systemFailure()).when(valueOperations).set(key, "5", ttl);

        assertDoesNotThrow(() -> cache.put(Organizations.ORG_A, userId, 5L));
    }

    @Test
    void decrementSwallowsRedisSystemException() {
        when(redisTemplate.execute(any(RedisScript.class), anyList())).thenThrow(systemFailure());

        assertDoesNotThrow(() -> cache.decrement(Organizations.ORG_A, userId));
    }

    @Test
    void resetSwallowsRedisSystemException() {
        doThrow(systemFailure()).when(valueOperations).set(key, "0", ttl);

        assertDoesNotThrow(() -> cache.reset(Organizations.ORG_A, userId));
    }

    @Test
    void incrementSwallowsRedisSystemExceptionWithoutRefreshingTtl() {
        when(redisTemplate.execute(any(RedisScript.class), eq(List.of(key)))).thenThrow(systemFailure());

        Optional<Long> result = assertDoesNotThrow(() -> cache.increment(Organizations.ORG_A, userId));

        assertTrue(result.isEmpty());
        verify(redisTemplate, never()).expire(key, ttl);
    }

    private static RedisSystemException systemFailure() {
        return new RedisSystemException("redis down", new RuntimeException("cause"));
    }
}
