package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.SessionSummary;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * One session of the summary (CON-502).
 *
 * @param sessionId the session
 * @param state the session state
 * @param startedAt when the session was created
 * @param endedAt when it ended, or null
 * @param chainVerdict the per-session chain verdict (CON open point 13)
 */
@SuppressWarnings("PMD.CommentSize")
public record SessionSummaryResponse(
        @JsonProperty("session_id") UUID sessionId,
        String state,
        @JsonProperty("started_at") Instant startedAt,
        @JsonProperty("ended_at") Instant endedAt,
        @JsonProperty("chain_verdict") String chainVerdict) {

    /**
     * Maps the domain session to the wire response.
     * @param session the domain session
     * @return the wire response
     */
    public static SessionSummaryResponse from(SessionSummary session) {
        return new SessionSummaryResponse(session.sessionId(), session.state(), session.startedAt(),
                session.endedAt(), session.chainVerdict());
    }
}
