package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

import java.time.Instant;

/**
 * A gap of the timeline (CON-108). A missing range is never a break. Sequence gaps carry
 * the missing {@code seq} range; heartbeat silences carry the last signal and the moment
 * the silence was observed instead.
 *
 * @param kind {@code SEQ_GAP} or {@code HEARTBEAT_GAP}
 * @param from the first sequence of the gap; 0 for a silence
 * @param to the last sequence of the gap; 0 for a silence
 * @param fromAt the last signal before a silence, or null for a sequence gap
 * @param toAt the moment a silence was observed, or null for a sequence gap
 * @param status {@code RECONCILED} or {@code UNEXPLAINED}
 */
@SuppressWarnings("PMD.CommentSize")
public record GapSummary(String kind, long from, long to, Instant fromAt, Instant toAt, String status) {

    /** Kind of a missing sequence range. */
    public static final String KIND_SEQ_GAP = "SEQ_GAP";

    /** Kind of a heartbeat silence beyond the offline threshold. */
    public static final String KIND_HEARTBEAT_GAP = "HEARTBEAT_GAP";

    /** A gap explained by a later arrival; information, not a flag (TML-011). */
    public static final String STATUS_RECONCILED = "RECONCILED";

    /** A gap with no registered explanation. */
    public static final String STATUS_UNEXPLAINED = "UNEXPLAINED";
}
