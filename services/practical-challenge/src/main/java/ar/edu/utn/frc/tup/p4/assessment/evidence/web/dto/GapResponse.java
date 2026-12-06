package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.GapSummary;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * A gap on the wire (CON-502).
 *
 * @param kind SEQ_GAP or HEARTBEAT_GAP
 * @param from the first sequence of the gap; 0 for a silence
 * @param to the last sequence of the gap; 0 for a silence
 * @param fromAt the last signal before a silence, or null for a sequence gap
 * @param toAt the moment a silence was observed, or null for a sequence gap
 * @param status RECONCILED or UNEXPLAINED
 */
@SuppressWarnings("PMD.CommentSize")
public record GapResponse(String kind, long from, long to,
        @JsonProperty("from_at") Instant fromAt, @JsonProperty("to_at") Instant toAt, String status) {

    /**
     * Maps the domain gap to the wire response.
     * @param gap the domain gap
     * @return the wire response
     */
    public static GapResponse from(GapSummary gap) {
        return new GapResponse(gap.kind(), gap.from(), gap.to(), gap.fromAt(), gap.toAt(), gap.status());
    }
}
