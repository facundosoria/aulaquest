package ar.edu.utn.frc.tup.p4.shared.events;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureCause;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.time.Instant;

/**
 * Academic outcome of a closed attempt. Fields that do not apply to the event
 * type are published as explicit nulls.
 *
 * @param status {@code APPROVED} or {@code DISAPPROVE}; null when the attempt was aborted
 * @param score rounded score used for the verdict, in the scale declared by {@code maxScore}; null without correction
 * @param maxScore highest score on the pinned challenge version's scale; null when unavailable
 * @param completedAt instant when the attempt closed
 * @param late whether the submission was late
 * @param attemptNumber attempt number of the student; null for recovery and LLM attempts
 * @param resolutionTime seconds between start and submission; null when not submitted
 * @param startedAt instant when the attempt started
 * @param submittedAt instant when the attempt was submitted; null when not submitted
 * @param approvalThreshold approval threshold of the pinned version
 * @param maxAttempts attempts allowed by the frozen cohort retry policy
 * @param lastAttempt whether this attempt used the last allowed slot
 * @param closureReason {@code CANCELLED}, {@code EXPIRED} or {@code ABANDONED}; null when completed
 * @param closureDetail reason written by whoever annulled the attempt
 * @param cause specific exceptional closure cause; null when it does not apply
 * @param requiredMinimumsMet original practical constraint; null for legacy or aborted closures
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({
    "status", "score", "max_score", "completed_at", "late", "attempt_number", "resolution_time",
    "started_at", "submitted_at", "approval_threshold", "max_attempts", "last_attempt",
    "closure_reason", "closure_detail", "cause", "required_minimums_met"})
@SuppressWarnings("PMD.CommentSize")
public record ChallengeClosureResult(
        @JsonProperty("status")
        String status,
        @JsonProperty("score")
        Integer score,
        @JsonProperty("max_score")
        Integer maxScore,
        @JsonProperty("completed_at")
        Instant completedAt,
        @JsonProperty("late")
        boolean late,
        @JsonProperty("attempt_number")
        Integer attemptNumber,
        @JsonProperty("resolution_time")
        Double resolutionTime,
        @JsonProperty("started_at")
        Instant startedAt,
        @JsonProperty("submitted_at")
        Instant submittedAt,
        @JsonProperty("approval_threshold")
        Integer approvalThreshold,
        @JsonProperty("max_attempts")
        Integer maxAttempts,
        @JsonProperty("last_attempt")
        boolean lastAttempt,
        @JsonProperty("closure_reason")
        String closureReason,
        @JsonProperty("closure_detail")
        String closureDetail,
        @JsonProperty("cause")
        ClosureCause cause,
        @JsonProperty("required_minimums_met")
        Boolean requiredMinimumsMet) {
}
