package com.utn.socialnotifications.chat.message.ratelimit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class RedisSendRateLimiterTest {

    private static final UUID AUTHOR = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final int MAX = 20;
    private static final Duration WINDOW = Duration.ofSeconds(10);
    private static final Instant START = Instant.parse("2026-10-04T20:00:00Z");
    private static final long WINDOW_SECONDS = 10L;

    private StringRedisTemplate redis;
    private ValueOperations<String, String> operations;
    private Map<String, Long> counters;
    private SimpleMeterRegistry meters;
    private MutableClock clock;

    @BeforeEach
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        operations = mock(ValueOperations.class);
        counters = new HashMap<>();
        meters = new SimpleMeterRegistry();
        clock = new MutableClock(START);
        when(redis.opsForValue()).thenReturn(operations);
        when(operations.increment(anyString()))
                .thenAnswer(call -> counters.merge(call.getArgument(0), 1L, Long::sum));
    }

    @Test
    void anAuthorUnderTheLimitSendsWithoutAskingTwice() {
        SendRateLimiter limiter = limiter();

        for (int attempt = 1; attempt < MAX; attempt++) {
            assertDoesNotThrow(() -> limiter.acquire(AUTHOR));
        }
    }

    @Test
    void theLastMessageOfTheLimitStillGoesThrough() {
        SendRateLimiter limiter = limiter();

        for (int attempt = 0; attempt < MAX; attempt++) {
            assertDoesNotThrow(() -> limiter.acquire(AUTHOR));
        }

        assertEquals(MAX, counters.get(keyOf(windowStartAt(START))));
    }

    @Test
    void oneMessageOverTheLimitIsRefusedWithTheSecondsLeftInTheWindow() {
        assertEquals(0, Math.floorMod(START.getEpochSecond(), WINDOW_SECONDS),
                "the window only holds until its end when the clock starts on a boundary");
        SendRateLimiter limiter = limiter();
        for (int attempt = 0; attempt < MAX; attempt++) {
            limiter.acquire(AUTHOR);
        }
        clock.advanceTo(START.plusSeconds(4));

        RateLimitedException refused = assertThrows(RateLimitedException.class, () -> limiter.acquire(AUTHOR));

        assertEquals(WINDOW_SECONDS - 4, refused.retryAfterSeconds());
    }

    @Test
    void theNextWindowStartsTheCountAgain() {
        SendRateLimiter limiter = limiter();
        for (int attempt = 0; attempt < MAX; attempt++) {
            limiter.acquire(AUTHOR);
        }
        assertThrows(RateLimitedException.class, () -> limiter.acquire(AUTHOR));
        clock.advanceTo(START.plusSeconds(WINDOW.toSeconds()));

        assertDoesNotThrow(() -> limiter.acquire(AUTHOR));

        assertEquals(2, counters.size());
        assertTrue(counters.containsValue(MAX + 1L));
        assertTrue(counters.containsValue(1L));
    }

    @Test
    void theKeyCarriesTheAuthorAndTheWindowAndNothingOfTheMessage() {
        SendRateLimiter limiter = limiter();

        limiter.acquire(AUTHOR);

        assertEquals(keyOf(windowStartAt(START)), counters.keySet().iterator().next());
        verify(operations, never()).set(anyString(), anyString());
    }

    @Test
    void theFirstHitOfAWindowIsTheOneThatGivesTheKeyItsLifetime() {
        SendRateLimiter limiter = limiter();

        limiter.acquire(AUTHOR);
        limiter.acquire(AUTHOR);

        verify(redis).expire(keyOf(windowStartAt(START)), WINDOW);
    }

    @Test
    void aRedisFailureLetsTheSendThroughAndIsCounted() {
        when(operations.increment(anyString())).thenThrow(new RedisConnectionFailureException("redis is down"));
        SendRateLimiter limiter = limiter();

        assertDoesNotThrow(() -> limiter.acquire(AUTHOR));

        assertEquals(1.0, meters.get("chat.message.ratelimit.failed").counter().count());
        assertEquals(0.0, meters.get("chat.message.ratelimit.rejected").counter().count());
    }

    @Test
    void aRefusalIsCounted() {
        SendRateLimiter limiter = limiter();
        for (int attempt = 0; attempt < MAX; attempt++) {
            limiter.acquire(AUTHOR);
        }

        assertThrows(RateLimitedException.class, () -> limiter.acquire(AUTHOR));

        assertEquals(1.0, meters.get("chat.message.ratelimit.rejected").counter().count());
    }

    @Test
    void withoutTheFlagTheRedisLimiterIsTheOnlyOneWired() {
        contextRunner().run(context -> assertSingleLimiter(context, RedisSendRateLimiter.class));
    }

    @Test
    void theDisabledFlagHandsThePipelineTheUnlimitedLimiter() {
        contextRunner().withPropertyValues("app.chat.rate-limit.enabled=false")
                .run(context -> {
                    SendRateLimiter unlimited = assertSingleLimiter(context, UnlimitedSendRateLimiter.class);

                    assertDoesNotThrow(() -> unlimited.acquire(AUTHOR));
                });
    }

    private SendRateLimiter limiter() {
        return new RedisSendRateLimiter(redis, new RateLimitProperties(true, MAX, WINDOW), clock, meters);
    }

    private String keyOf(final long windowStart) {
        return RedisSendRateLimiter.KEY_PREFIX + AUTHOR + ":" + windowStart;
    }

    private long windowStartAt(final Instant instant) {
        return instant.getEpochSecond() - Math.floorMod(instant.getEpochSecond(), WINDOW_SECONDS);
    }

    private ApplicationContextRunner contextRunner() {
        return new ApplicationContextRunner()
                .withUserConfiguration(RateLimitConfig.class, RedisSendRateLimiter.class,
                        UnlimitedSendRateLimiter.class)
                .withBean(StringRedisTemplate.class, () -> mock(StringRedisTemplate.class))
                .withBean(MeterRegistry.class, () -> new SimpleMeterRegistry())
                .withBean(Clock.class, () -> Clock.fixed(START, ZoneOffset.UTC));
    }

    private SendRateLimiter assertSingleLimiter(final AssertableApplicationContext context, final Class<?> expected) {
        String[] wired = context.getBeanNamesForType(SendRateLimiter.class);
        assertEquals(1, wired.length);
        SendRateLimiter limiter = context.getBean(wired[0], SendRateLimiter.class);
        assertEquals(expected, limiter.getClass());
        return limiter;
    }

    private static final class MutableClock extends Clock {

        private Instant current;

        private MutableClock(final Instant start) {
            this.current = start;
        }

        void advanceTo(final Instant next) {
            this.current = next;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
