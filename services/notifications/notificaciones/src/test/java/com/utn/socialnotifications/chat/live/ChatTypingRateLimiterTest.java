package com.utn.socialnotifications.chat.live;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChatTypingRateLimiterTest {

    private static final Instant T0 = Instant.parse("2026-10-25T12:00:00Z");

    private final MovableClock clock = new MovableClock(T0);
    private final ChatTypingRateLimiter limiter = new ChatTypingRateLimiter(Duration.ofSeconds(2), clock);
    private final UUID user = UUID.randomUUID();
    private final UUID channel = UUID.randomUUID();

    @Test
    void acceptsOneFramePerUserAndChannelInsideTheWindow() {
        assertTrue(limiter.allow(user, channel));
        assertFalse(limiter.allow(user, channel));
        assertTrue(limiter.allow(UUID.randomUUID(), channel));
    }

    @Test
    void stopsAreCountedApartFromStartsAndLimitedPerPersonAndChannel() {
        assertTrue(limiter.allow(user, channel));
        assertTrue(limiter.allowStop(user, channel));
        assertTrue(limiter.allowStop(UUID.randomUUID(), channel));
        assertTrue(limiter.allowStop(user, UUID.randomUUID()));
    }

    @Test
    void aRepeatedStopWithNoStartInBetweenIsDropped() {
        assertTrue(limiter.allow(user, channel));
        assertTrue(limiter.allowStop(user, channel));

        clock.at(T0.plusMillis(500));
        assertFalse(limiter.allowStop(user, channel));
        clock.at(T0.plusMillis(1500));
        assertFalse(limiter.allowStop(user, channel));
    }

    @Test
    void aStopIsAcceptedAgainOnceTheWindowHasPassed() {
        assertTrue(limiter.allowStop(user, channel));

        clock.at(T0.plusSeconds(3));

        assertTrue(limiter.allowStop(user, channel));
    }

    @Test
    void aStopThatFollowsANewStartIsToldEvenInsideTheWindowOfTheLastStop() {
        // The sequence that lost a stop: the indicator of the others lives 3 s, so a dropped stop
        // leaves "typing" on the screen for that long.
        assertTrue(limiter.allow(user, channel));              // 0.0 s: start
        clock.at(T0.plusMillis(500));
        assertTrue(limiter.allowStop(user, channel));          // 0.5 s: stop
        clock.at(T0.plusMillis(2100));
        assertTrue(limiter.allow(user, channel));              // 2.1 s: start, the first window passed
        clock.at(T0.plusMillis(2300));

        assertTrue(limiter.allowStop(user, channel));          // 2.3 s: stop, inside the window of 0.5 s
    }

    @Test
    void thatStopIsTheOnlyOneTold() {
        assertTrue(limiter.allow(user, channel));
        clock.at(T0.plusMillis(500));
        assertTrue(limiter.allowStop(user, channel));
        clock.at(T0.plusMillis(2100));
        assertTrue(limiter.allow(user, channel));
        clock.at(T0.plusMillis(2300));
        assertTrue(limiter.allowStop(user, channel));

        clock.at(T0.plusMillis(2400));

        assertFalse(limiter.allowStop(user, channel));
    }

    @Test
    void aFloodOfAlternatingFramesIsStillBoundedByTheStartWindow() {
        int stopsTold = 0;
        for (int step = 0; step < 20; step++) {
            clock.at(T0.plusMillis(step * 100L));
            limiter.allow(user, channel);
            if (limiter.allowStop(user, channel)) {
                stopsTold++;
            }
        }

        // 2 s of frames every 100 ms: at most one stop per accepted start, plus the first one.
        assertTrue(stopsTold <= 2, "stops told: " + stopsTold);
    }

    /** A clock the test moves by hand. */
    private static final class MovableClock extends Clock {

        private Instant now;

        MovableClock(final Instant start) {
            this.now = start;
        }

        void at(final Instant instant) {
            this.now = instant;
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
            return now;
        }
    }
}
