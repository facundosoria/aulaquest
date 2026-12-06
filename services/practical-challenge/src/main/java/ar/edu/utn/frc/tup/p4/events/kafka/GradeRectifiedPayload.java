package ar.edu.utn.frc.tup.p4.events.kafka;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Payload of the event that tells Motor a professor changed the final grade of an attempt
 * ({@code CHALLENGE_GRADE_RECTIFIED}, version 1). Motor recalculates the result on the same
 * attempt; it is a recalculation, not a retry. The fields and their rules are the ones Motor
 * already validates for theoretical challenges.
 * @param attemptId the adjusted attempt, also the Kafka key
 * @param gradeRevision the revision this change creates, two or more
 * @param previousQuality the grade it replaces, for audit only
 * @param quality the confirmed grade, 0 to 100 with at most two decimals, never rounded
 * @param auditId the stable id of the adjustment, a UUID that Motor uses for idempotency
 * @param reason why the grade changed
 * @param performedByUserId the professor who confirmed the grade
 * @param rectifiedAt when the professor confirmed it
 * @param minimumsWaived {@code true} when the professor waived the failed required minimums of a global plan
 *        attempt, so Motor takes the verdict of this revision from the grade alone; {@code null} otherwise, and
 *        then the key is omitted so Motor keeps applying the minimums
 * @param criteria complete breakdown of criteria or dimensions for this revision, or {@code null} for global
 *        adjustments (omitted when null)
 * @param requiredMinimumsMet whether the revision satisfies all required minimums, or {@code null} when not
 *        applicable (omitted when null)
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record GradeRectifiedPayload(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("grade_revision") int gradeRevision,
        @JsonProperty("previous_quality") BigDecimal previousQuality,
        @JsonProperty("quality") BigDecimal quality,
        @JsonProperty("audit_id") UUID auditId,
        @JsonProperty("reason") String reason,
        @JsonProperty("performed_by_user_id") String performedByUserId,
        @JsonProperty("rectified_at") Instant rectifiedAt,
        @JsonProperty("minimums_waived")
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean minimumsWaived,
        @JsonProperty("criteria")
        @JsonInclude(JsonInclude.Include.NON_NULL) List<RectifiedCriterion> criteria,
        @JsonProperty("required_minimums_met")
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean requiredMinimumsMet) {

    /**
     * Enforces defensive copying when {@code criteria} is present while keeping {@code null} as {@code null}
     * so global adjustments omit the field on the wire.
     */
    public GradeRectifiedPayload {
        if (criteria != null) {
            criteria = List.copyOf(criteria);
        }
    }

    /**
     * Compatibility constructor for global grade adjustments without criterion breakdown or minimum status.
     *
     * @param attempt the adjusted attempt
     * @param revision the revision this change creates
     * @param priorQuality the grade it replaces
     * @param confirmedQuality the confirmed grade
     * @param audit the stable id of the adjustment
     * @param adjustmentReason why the grade changed
     * @param actor the professor who confirmed the grade
     * @param rectifiedInstant when the professor confirmed it
     * @param waived whether failed required minimums were waived, or null
     */
    public GradeRectifiedPayload(String attempt, int revision, BigDecimal priorQuality, BigDecimal confirmedQuality,
            UUID audit, String adjustmentReason, String actor, Instant rectifiedInstant, Boolean waived) {
        this(attempt, revision, priorQuality, confirmedQuality, audit, adjustmentReason, actor, rectifiedInstant,
                waived, null, null);
    }
}
