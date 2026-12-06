package ar.edu.utn.frc.tup.p4.clients.impl;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Test {@link Clock} that only moves when a test advances it, so time-driven behaviour (the breaker's open duration)
 * is exercised without sleeping. The zone is fixed at UTC.
 */
final class MutableClock extends Clock {

    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

    private volatile Instant now = START;

    /**
     * Moves the clock forward.
     *
     * @param amount how far to move it
     */
    void advance(Duration amount) {
        now = now.plus(amount);
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }

    @Override
    public Instant instant() {
        return now;
    }
}
