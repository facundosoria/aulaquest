package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Read-only view of an active session that the gap sweep needs.
 *
 * @param sessionId session identifier
 * @param lastSignalAt last signal of the app, or null when it never signalled
 * @param lastClientSeq highest accepted client seq (the head of the chain)
 */
public record SessionWatch(UUID sessionId, Instant lastSignalAt, long lastClientSeq) {

    /** Validates the required fields. */
    public SessionWatch {
        Objects.requireNonNull(sessionId, "sessionId is required");
    }
}
