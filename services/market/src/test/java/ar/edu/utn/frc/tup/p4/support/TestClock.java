package ar.edu.utn.frc.tup.p4.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Test {@link Clock} that only moves when a test moves it, always in UTC. A
 * {@link Clock#fixed} clock never goes stale; the snapshot-backed gauges need
 * one that does.
 */
public final class TestClock extends Clock {

    private volatile Instant now;

    /**
     * Starts the clock.
     *
     * @param start the first instant it reports
     */
    public TestClock(Instant start) {
        this.now = start;
    }

    /**
     * Moves the clock forward (or back, with a negative amount).
     *
     * @param amount how far to move it
     */
    public void advance(Duration amount) {
        now = now.plus(amount);
    }

    /**
     * Sets the clock to an instant.
     *
     * @param instant the instant to report from now on
     */
    public void set(Instant instant) {
        now = instant;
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
