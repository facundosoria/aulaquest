package com.utn.socialnotifications.chat.retention.service;

import java.time.Instant;

/**
 * Service for scheduled retention expiration sweeps and pre-expiration warning dispatch (HU 5/2 - T05).
 *
 * <p>Enforces automated lifecycle transitions for academic channels:</p>
 * <ul>
 *   <li>Emits {@code chat.retention.expiring} pre-warnings within the window configured by PAR-17 (BR-02).</li>
 *   <li>Transitions channels whose retention expired to {@code PENDIENTE_DE_DECISION} (BR-01, BR-03)
 *       and emits {@code chat.retention.expired}.</li>
 * </ul>
 * <p>Never alters, purges, or anonymizes chat messages.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface RetentionExpirationService {

    /**
     * Executes both the expiration transition and warning dispatch for the current instant.
     *
     * @param now reference instant.
     * @return total count of channels processed (expired + warned).
     */
    int processDueRetention(Instant now);

    /**
     * Finds and transitions channels whose retention has expired to {@code PENDIENTE_DE_DECISION},
     * emitting the corresponding {@code chat.retention.expired} domain event (BR-01, BR-03).
     *
     * @param now reference instant.
     * @return count of expired channels transitioned.
     */
    int processExpirations(Instant now);

    /**
     * Finds channels approaching expiration within the pre-expiration warning window (PAR-17),
     * marks them with warning sent, and emits the {@code chat.retention.expiring} domain event (BR-02).
     *
     * @param now reference instant.
     * @return count of warning events emitted.
     */
    int processWarnings(Instant now);
}
