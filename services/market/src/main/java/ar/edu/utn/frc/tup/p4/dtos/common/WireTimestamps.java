package ar.edu.utn.frc.tup.p4.dtos.common;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;

/**
 * Timestamps on the HTTP wire (Task #14349). The Mercado stores them as
 * {@link LocalDateTime} values in the zone of the application {@link Clock},
 * which is the zone of the server. Responses send them as an {@link Instant}
 * (ISO-8601 with {@code Z}), so the same moment reads the same in every
 * environment and the client shows it in its own zone.
 */
public final class WireTimestamps {

    /**
     * Not instantiable: static helpers only.
     */
    private WireTimestamps() {
    }

    /**
     * Instant of a stored timestamp.
     *
     * @param stored value stored in the zone of the clock, or {@code null}
     * @param clock application clock
     * @return the same moment as an instant, or {@code null}
     */
    public static Instant of(LocalDateTime stored, Clock clock) {
        return stored == null ? null : stored.atZone(clock.getZone()).toInstant();
    }
}
