package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Detection fact of a gap of a session (ING-006). It is written once and never updated; its
 * {@link GapStatus} is derived from the reconciliations linked to it. A {@link GapKind#SEQ_GAP}
 * carries a {@link SeqRange} and no silence; a {@link GapKind#HEARTBEAT_GAP} carries a
 * {@link SilenceInterval} and no range. Sequence gaps and silences are always separate rows.
 *
 * @param id gap identifier
 * @param sessionId session whose evidence has the gap
 * @param kind sequence or heartbeat gap
 * @param seqRange missing client seq range, only for {@link GapKind#SEQ_GAP}
 * @param silence observed silence, only for {@link GapKind#HEARTBEAT_GAP}
 * @param cause why the gap was recorded
 * @param detectedAt when the server detected it
 */
@SuppressWarnings("PMD.CommentSize")
public record AssessmentGap(
        UUID id,
        UUID sessionId,
        GapKind kind,
        SeqRange seqRange,
        SilenceInterval silence,
        GapCause cause,
        Instant detectedAt) {

    /** Validates that the shape matches the kind. */
    public AssessmentGap {
        Objects.requireNonNull(id, "id is required");
        Objects.requireNonNull(sessionId, "sessionId is required");
        Objects.requireNonNull(kind, "kind is required");
        Objects.requireNonNull(cause, "cause is required");
        Objects.requireNonNull(detectedAt, "detectedAt is required");
        boolean sequence = kind == GapKind.SEQ_GAP;
        if (sequence != (seqRange != null) || sequence == (silence != null)) {
            throw new IllegalArgumentException("A " + kind + " needs exactly its own interval");
        }
    }

    /**
     * Creates a new sequence gap.
     *
     * @param sessionId session whose evidence has the gap
     * @param range missing client seq range
     * @param detectedAt when the server detected it
     * @return the gap, with a fresh id
     */
    public static AssessmentGap sequence(UUID sessionId, SeqRange range, Instant detectedAt) {
        return new AssessmentGap(UUID.randomUUID(), sessionId, GapKind.SEQ_GAP,
                Objects.requireNonNull(range, "range is required"), null, GapCause.MISSING_SEQ_RANGE, detectedAt);
    }

    /**
     * Creates a new heartbeat gap.
     *
     * @param sessionId session whose app went silent
     * @param silence observed silence
     * @param detectedAt when the server detected it
     * @return the gap, with a fresh id
     */
    public static AssessmentGap heartbeat(UUID sessionId, SilenceInterval silence, Instant detectedAt) {
        return new AssessmentGap(UUID.randomUUID(), sessionId, GapKind.HEARTBEAT_GAP, null,
                Objects.requireNonNull(silence, "silence is required"), GapCause.HEARTBEAT_SILENCE, detectedAt);
    }
}
