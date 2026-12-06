package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * A closed challenge attempt of T03, normalized from any payload format the
 * events come in. It is the unit the activity metrics are computed from.
 *
 * @param courseId course the attempt belongs to
 * @param studentId student who made the attempt
 * @param challengeId challenge attempted, or null when the event omits it
 * @param challengeType NORMAL, LIVES or LLM in upper case, or null when the
 *     event omits it
 * @param occurredAt instant of the attempt: the envelope timestamp
 * @param verdict how the attempt counts for the approval and failure rates
 * @param lastAttempt whether the attempt used up the attempts the challenge
 *     allows: a failure then fails the challenge (PRD RF-DES-07)
 * @param resolutionSeconds seconds the attempt took, or null when omitted
 * @param xp XP the attempt awarded, or null when omitted
 */
@SuppressWarnings("PMD.CommentSize")
@Builder
public record AttemptFact(String courseId, String studentId, String challengeId, String challengeType,
                          Instant occurredAt, Verdict verdict, boolean lastAttempt, BigDecimal resolutionSeconds,
                          BigDecimal xp) {

    /** Demands what a fact needs to be attributed and placed in time. */
    public AttemptFact {
        Objects.requireNonNull(courseId, "courseId");
        Objects.requireNonNull(studentId, "studentId");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    /** Outcome of a closed attempt. */
    public enum Verdict {

        /** The attempt passed: it counts as approved. */
        APPROVED,

        /** The attempt failed: it counts as disapproved. */
        DISAPPROVED,

        /** Aborted or unknown status: activity only, outside the rates. */
        NONE
    }
}
