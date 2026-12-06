package ar.edu.utn.frc.tup.p4.events.kafka;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Freeze fact consumed by Motor before a later grade-ready event. Persisted reporting identifiers
 * and deadline facts also let Backoffice ingest the event without reading student work.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@SuppressWarnings("PMD.CommentSize")
public class AttemptFinalizedPayload {

    /**
     * Id of the attempt that was finalized, owned by the Engine (Tema 03).
     */
    @JsonProperty("attempt_id")
    private String attemptId;

    /**
     * Instant the attempt was frozen. On the wire it is an ISO-8601 UTC
     * string and it always equals the {@code submission_datetime} returned
     * by {@code GET /api/practical-challenge/attempts/{id}/finalized}.
     */
    @JsonProperty("submitted_at")
    private Instant submittedAt;

    /** Institutional course owned by the persisted challenge; null when unavailable. */
    @JsonProperty("course_id")
    private String courseId;

    /** Cohort captured on the attempt, falling back to the challenge's recorded cohort. */
    @JsonProperty("course_cohort_id")
    private String courseCohortId;

    /** Persisted student identity; null when unavailable on a legacy attempt. */
    @JsonProperty("student_id")
    private String studentId;

    /** Engine challenge identity; null when unavailable. */
    @JsonProperty("challenge_id")
    private String challengeId;

    /** Deadline recorded by Motor; null when it was not supplied. */
    @JsonProperty("deadline")
    private Instant deadline;

    /** True only for a student submit after the deadline; automatic freezes are never late. */
    @JsonProperty("is_late")
    private Boolean late;

    /**
     * Retains callers that construct the original minimal payload.
     * @param attempt attempt identity
     * @param submitted freeze instant
     */
    public AttemptFinalizedPayload(String attempt, Instant submitted) {
        this(attempt, submitted, null, null, null, null, null, null);
    }
}
