package com.utn.socialnotifications.notifications.channels.mail.ratelimit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class InMemoryTokenBucketTest {

    private static final long WINDOW = 60_000L;

    @Test
    void allowsExactlyMaxTokensPerWindow() {
        MutableClock clock = new MutableClock(0L);
        TokenBucket bucket = new InMemoryTokenBucket(clock);
        for (int index = 0; index < 5; index++) {
            assertTrue(bucket.tryConsume("producer:a", 5, WINDOW), "token " + (index + 1) + " should be allowed");
        }
        assertFalse(bucket.tryConsume("producer:a", 5, WINDOW), "token 6 must be rejected");
    }

    @Test
    void resetsAfterWindowElapses() {
        MutableClock clock = new MutableClock(0L);
        TokenBucket bucket = new InMemoryTokenBucket(clock);
        assertTrue(bucket.tryConsume("producer:a", 1, WINDOW));
        assertFalse(bucket.tryConsume("producer:a", 1, WINDOW));
        clock.advance(WINDOW);
        assertTrue(bucket.tryConsume("producer:a", 1, WINDOW));
    }

    @Test
    void keepsWindowsIndependentPerKey() {
        MutableClock clock = new MutableClock(0L);
        TokenBucket bucket = new InMemoryTokenBucket(clock);
        assertTrue(bucket.tryConsume("producer:a", 1, WINDOW));
        assertFalse(bucket.tryConsume("producer:a", 1, WINDOW));
        assertTrue(bucket.tryConsume("producer:b", 1, WINDOW));
    }

    @Test
    void rejectsZeroOrNegativeLimits() {
        MutableClock clock = new MutableClock(0L);
        TokenBucket bucket = new InMemoryTokenBucket(clock);
        assertFalse(bucket.tryConsume("producer:a", 0, WINDOW));
        assertFalse(bucket.tryConsume("producer:a", -1, WINDOW));
    }

    private static final class MutableClock extends Clock {

        private long now;

        MutableClock(final long startMillis) {
            this.now = startMillis;
        }

        void advance(final long millis) {
            this.now += millis;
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
            return Instant.ofEpochMilli(this.now);
        }
    }
}