package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Idempotent activation command for a practical attempt whose workspace is READY and whose
 * desktop session is authenticated and live.
 *
 * @param attemptId Motor attempt identity
 * @param studentId student who owns the attempt
 * @param courseId course context of the attempt
 * @param desktopSessionId live session Motor observed, or null
 * @param startedAt authoritative academic start decided by Motor
 * @param deadline academic deadline decided by Motor, or null when unlimited
 * @param activationKey immutable activation identity reused by every retry
 * @param onTimeLimit effective time-limit action of the pinned version (CLOSE, SUBMIT or MARK_LATE), or null
 * @param lateUntil until when a late delivery is accepted (deadline plus the abandonment cutoff), only with
 *        MARK_LATE and a deadline; null otherwise
 */
@SuppressWarnings("PMD.CommentSize")
public record PracticalAttemptActivationRequest(
        @JsonProperty("attempt_id")
        UUID attemptId,

        @JsonProperty("student_id")
        UUID studentId,

        @JsonProperty("course_id")
        UUID courseId,

        @JsonProperty("desktop_session_id")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String desktopSessionId,

        @JsonProperty("started_at")
        Instant startedAt,

        @JsonProperty("deadline")
        Instant deadline,

        @JsonProperty("activation_key")
        UUID activationKey,

        @JsonProperty("on_time_limit")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String onTimeLimit,

        @JsonProperty("late_until")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Instant lateUntil) {
}
