package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * One session of the attempt summary (CON-502).
 *
 * @param sessionId the session
 * @param state the session state
 * @param startedAt when the session was created
 * @param endedAt when it ended, or null
 * @param chainVerdict the per-session chain verdict (CON open point 13)
 */
@SuppressWarnings("PMD.CommentSize")
public record SessionSummary(UUID sessionId, String state, Instant startedAt, Instant endedAt, String chainVerdict) {
}
