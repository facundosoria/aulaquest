package ar.edu.utn.frc.tup.p4.attempts.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Dates a challenge is open on its Roadmap node, for a course cohort.
 * The opening is inclusive and the closing is exclusive, like the Roadmap
 * contract; a null bound leaves that side open.
 *
 * @param from inclusive opening instant, or null when open from the start
 * @param until exclusive closing instant, or null when it never closes
 */
public record AttemptAvailabilityWindow(Instant from, Instant until) {

    /** Window without bounds, used when no Roadmap window was reported. */
    public static final AttemptAvailabilityWindow UNRESTRICTED = new AttemptAvailabilityWindow(null, null);

    /**
     * Tells whether a new attempt may start at the given instant.
     *
     * @param now instant to evaluate, never null
     * @return whether the window is open
     */
    public boolean isOpenAt(Instant now) {
        Objects.requireNonNull(now, "now");
        return (from == null || !now.isBefore(from)) && (until == null || now.isBefore(until));
    }
}
