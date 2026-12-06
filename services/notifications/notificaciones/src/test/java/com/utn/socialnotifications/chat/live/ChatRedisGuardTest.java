package com.utn.socialnotifications.chat.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

class ChatRedisGuardTest {

    @Test
    void threeFailuresSkipRedisUntilTheCooldownEnds() {
        long[] now = {1_000L};
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        ChatRedisGuard guard = new ChatRedisGuard(meters, () -> now[0]);

        assertTrue(guard.allow());
        guard.failure();
        guard.failure();
        assertTrue(guard.allow());
        guard.failure();

        assertFalse(guard.allow());
        assertFalse(guard.allow());
        assertEquals(2.0, meters.counter("chat.redis.circuit.rejected").count());

        now[0] += ChatRedisGuard.OPEN_FOR.toMillis();
        assertTrue(guard.allow());
        guard.success();
        assertTrue(guard.allow());
        assertEquals(2.0, meters.counter("chat.redis.circuit.rejected").count());
    }

    @Test
    void aFailedTrialOpensTheGuardAgain() {
        long[] now = {1_000L};
        ChatRedisGuard guard = new ChatRedisGuard(new SimpleMeterRegistry(), () -> now[0]);
        guard.failure();
        guard.failure();
        guard.failure();

        now[0] += ChatRedisGuard.OPEN_FOR.toMillis();
        assertTrue(guard.allow());
        guard.failure();

        assertFalse(guard.allow());
    }
}
