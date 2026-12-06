package ar.edu.utn.frc.tup.p4.shared.events;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Snapshot payload of {@link ChallengeEventTypes#CHALLENGE_RESULT_RECTIFIED}.
 * Publication follows the Accounting-confirmed release policy in docs/reference/grade-rectification.md.
 * {@code target_coins} and {@code target_experience} are the total the attempt is now worth,
 * not a delta to credit again.
 *
 * @param userId student who took the attempt
 * @param courseId course context
 * @param attemptId rectified attempt
 * @param challengeId challenge identity
 * @param contentType {@code THEORETICAL} or {@code PRACTICAL}
 * @param closureEventId original closure event, the base settlement; null when it was purged
 * @param resultRevision Motor result revision, starting at one with the first result
 * @param previousResultRevision Motor result revision this one replaces
 * @param source academic authority
 * @param sourceRevision academic revision of the authority
 * @param sourceQuality source grade, from 0 to 100
 * @param status {@code APPROVED} or {@code DISAPPROVE}
 * @param previousStatus status this revision replaces
 * @param score Motor score after late policy, rounded to a whole number like the closure score
 * @param previousScore score this revision replaces
 * @param targetCoins coins the attempt is now worth
 * @param targetExperience experience the attempt is now worth
 * @param previousCoins coins Motor attributed before, for audit only
 * @param previousExperience experience Motor attributed before, for audit only
 * @param auditId source audit identity
 * @param reason source reason for the change
 * @param performedByUserId source actor, kept as text
 * @param rectifiedAt time the authority confirmed the change
 * @param appliedAt time Motor applied it
 * @param requiredMinimumsMet original practical constraint, unchanged by grade-only rectifications
 * @param minimumsWaived {@code true} when this revision waived the failed required minimums, so the status comes
 *        from the grade alone while {@code required_minimums_met} stays {@code false}; omitted otherwise
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({
    "id_user", "id_course", "id_attempt", "challenge_id", "content_type", "closure_event_id",
    "result_revision", "previous_result_revision", "source", "source_revision", "source_quality",
    "status", "previous_status", "score", "previous_score", "target_coins", "target_experience",
    "previous_coins", "previous_experience", "audit_id", "reason", "performed_by_user_id",
    "rectified_at", "applied_at", "required_minimums_met", "minimums_waived"})
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record ChallengeResultRectifiedPayload(
        @JsonProperty("id_user")
        UUID userId,
        @JsonProperty("id_course")
        UUID courseId,
        @JsonProperty("id_attempt")
        UUID attemptId,
        @JsonProperty("challenge_id")
        UUID challengeId,
        @JsonProperty("content_type")
        String contentType,
        @JsonProperty("closure_event_id")
        UUID closureEventId,
        @JsonProperty("result_revision")
        int resultRevision,
        @JsonProperty("previous_result_revision")
        int previousResultRevision,
        @JsonProperty("source")
        String source,
        @JsonProperty("source_revision")
        int sourceRevision,
        @JsonProperty("source_quality")
        BigDecimal sourceQuality,
        @JsonProperty("status")
        String status,
        @JsonProperty("previous_status")
        String previousStatus,
        @JsonProperty("score")
        Integer score,
        @JsonProperty("previous_score")
        Integer previousScore,
        @JsonProperty("target_coins")
        BigDecimal targetCoins,
        @JsonProperty("target_experience")
        Integer targetExperience,
        @JsonProperty("previous_coins")
        BigDecimal previousCoins,
        @JsonProperty("previous_experience")
        Integer previousExperience,
        @JsonProperty("audit_id")
        String auditId,
        @JsonProperty("reason")
        String reason,
        @JsonProperty("performed_by_user_id")
        String performedByUserId,
        @JsonProperty("rectified_at")
        Instant rectifiedAt,
        @JsonProperty("applied_at")
        Instant appliedAt,
        @JsonProperty("required_minimums_met")
        Boolean requiredMinimumsMet,
        @JsonProperty("minimums_waived")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean minimumsWaived) {
}
