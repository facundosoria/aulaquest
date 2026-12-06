package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Observed heartbeat silence. {@code from} is the last signal of the app; {@code to} is the moment
 * the silence was observed, because gap rows are append-only and the real end is still unknown.
 *
 * @param from last signal received before the silence
 * @param to moment the silence was observed, not before {@code from}
 */
@SuppressWarnings("PMD.CommentSize")
public record SilenceInterval(Instant from, Instant to) {

    /** Validates the bounds. */
    public SilenceInterval {
        Objects.requireNonNull(from, "from is required");
        Objects.requireNonNull(to, "to is required");
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("A silence cannot end before it starts");
        }
    }
}
