package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * Authoritative activation sent by the Motor once the workspace is READY and the
 * authenticated desktop is currently connected. All members are snake_case.
 *
 * @param attemptId the attempt being activated
 * @param studentId the student that owns it
 * @param courseId the course the attempt belongs to
 * @param startedAt authoritative academic start
 * @param deadline authoritative academic deadline, null when unlimited
 * @param activationKey immutable activation identity of the Motor
 * @param desktopSessionId session that proved the connection, null for a non-desktop attempt
 * @param onTimeLimit what Motor does when the time is up ({@code CLOSE}, {@code SUBMIT} or {@code MARK_LATE}),
 *        null when Motor does not send it; an unknown value is treated as absent
 * @param lateUntil until when Motor accepts a late delivery ({@code MARK_LATE} only), null otherwise
 */
@Schema(description = "Authoritative activation of a practical attempt")
@SuppressWarnings("PMD.CommentSize")
public record AttemptActivationRequest(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("student_id") String studentId,
        @JsonProperty("course_id") String courseId,
        @JsonProperty("started_at") Instant startedAt,
        @JsonProperty("deadline") Instant deadline,
        @JsonProperty("activation_key") String activationKey,
        @JsonProperty("desktop_session_id") String desktopSessionId,
        @JsonProperty("on_time_limit") @Schema(example = "MARK_LATE") String onTimeLimit,
        @JsonProperty("late_until") Instant lateUntil) {
}
