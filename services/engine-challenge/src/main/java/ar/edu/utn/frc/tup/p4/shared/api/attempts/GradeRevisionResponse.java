package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Grade revision received for an attempt and what Motor did with it.
 *
 * @param attemptId revised attempt
 * @param source academic authority
 * @param sourceRevision academic revision
 * @param sourceAuditId authority audit identity
 * @param sourceEventId event that carried the revision; null when recovered from a snapshot
 * @param previousQuality source grade the revision replaces
 * @param quality new source grade
 * @param previousScore Motor score before
 * @param proposedScore Motor score after
 * @param previousVerdict verdict before
 * @param proposedVerdict verdict after
 * @param previousCoins coins before
 * @param proposedCoins coins after
 * @param previousExperience experience before
 * @param proposedExperience experience after
 * @param reason authority reason
 * @param performedByUserId authority actor, as text
 * @param rectifiedAt time the authority confirmed the revision
 * @param receivedAt time Motor received it
 * @param applicationStatus PENDING, APPLIED, SUPERSEDED or CONFLICT
 * @param statusUpdatedAt time the status last changed
 * @param conflictReason why the revision is in CONFLICT, for example {@code manual-grade}; null otherwise
 * @param minimumsWaived whether the authority waived the failed required minimums for this revision
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
@Schema(description = "Grade revision received for an attempt and its application state")
public record GradeRevisionResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,
        String source,
        @JsonProperty("source_revision")
        Integer sourceRevision,
        @JsonProperty("source_audit_id")
        String sourceAuditId,
        @JsonProperty("source_event_id")
        UUID sourceEventId,
        @JsonProperty("previous_quality")
        BigDecimal previousQuality,
        BigDecimal quality,
        @JsonProperty("previous_score")
        BigDecimal previousScore,
        @JsonProperty("proposed_score")
        BigDecimal proposedScore,
        @JsonProperty("previous_verdict")
        AcademicResultStatus previousVerdict,
        @JsonProperty("proposed_verdict")
        AcademicResultStatus proposedVerdict,
        @JsonProperty("previous_coins")
        BigDecimal previousCoins,
        @JsonProperty("proposed_coins")
        BigDecimal proposedCoins,
        @JsonProperty("previous_experience")
        Integer previousExperience,
        @JsonProperty("proposed_experience")
        Integer proposedExperience,
        String reason,
        @JsonProperty("performed_by_user_id")
        String performedByUserId,
        @JsonProperty("rectified_at")
        Instant rectifiedAt,
        @JsonProperty("received_at")
        Instant receivedAt,
        @JsonProperty("application_status")
        String applicationStatus,
        @JsonProperty("status_updated_at")
        Instant statusUpdatedAt,
        @JsonProperty("conflict_reason")
        String conflictReason,
        @JsonProperty("minimums_waived")
        boolean minimumsWaived) {
}
