package ar.edu.utn.frc.tup.p4.services;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Clock in UTC, like the production container, whose instant a test sets (Task #14341).
 */
final class SettableUtcClock extends Clock {

    private volatile Instant now = Instant.parse("2026-11-18T12:00:00Z");

    void set(String instant) {
        now = Instant.parse(instant);
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return Clock.fixed(now, zone);
    }

    @Override
    public Instant instant() {
        return now;
    }
}
