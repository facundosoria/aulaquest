package ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One grade adjustment as the professor reads it.
 *
 * @param adjustmentId the stable identifier of the adjustment
 * @param attemptId the adjusted attempt
 * @param gradeRevision the revision it creates
 * @param previousQuality the grade it replaces, or null
 * @param quality the confirmed grade
 * @param reason why the grade changed
 * @param performedByUserId the professor who confirmed it
 * @param confirmedAt when it was confirmed
 * @param correctionId the correction it modifies, or null for an inline attempt, which has none
 * @param codeReviewId the cited code review, or null
 * @param minimumsWaived whether the adjustment waived the failed required minimums of the attempt
 * @param origin who appended the revision: MANUAL, RECALCULATION, RETEST or INTEGRITY
 * @param requiredMinimumsMet whether the revision satisfied all required minimums, or null when not applicable
 *        (omitted when null)
 * @param criteriaRevision {@code true} when this revision carries a criterion or dimension snapshot, or null for
 *        global revisions (omitted when null)
 * @param criteria immutable criterion or dimension snapshot rows for this revision, or null for global revisions
 *        (omitted when null)
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record GradeAdjustmentResponse(
        @JsonProperty("adjustment_id") UUID adjustmentId,
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("grade_revision") int gradeRevision,
        @JsonProperty("previous_quality") BigDecimal previousQuality,
        @JsonProperty("quality") BigDecimal quality,
        @JsonProperty("reason") String reason,
        @JsonProperty("performed_by_user_id") String performedByUserId,
        @JsonProperty("confirmed_at") Instant confirmedAt,
        @JsonProperty("correction_id") UUID correctionId,
        @JsonProperty("code_review_id") UUID codeReviewId,
        @JsonProperty("minimums_waived") boolean minimumsWaived,
        @JsonProperty("origin") String origin,
        @JsonProperty("required_minimums_met")
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean requiredMinimumsMet,
        @JsonProperty("criteria_revision")
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean criteriaRevision,
        @JsonProperty("criteria")
        @JsonInclude(JsonInclude.Include.NON_NULL) List<GradeAdjustmentCriterionResponse> criteria) {

    /**
     * Enforces defensive copying when {@code criteria} is present while keeping {@code null} as {@code null}
     * so global responses omit the field on the wire.
     */
    public GradeAdjustmentResponse {
        if (criteria != null) {
            criteria = List.copyOf(criteria);
        }
    }

    /**
     * Compatibility constructor for global grade adjustment responses without criterion breakdown fields.
     *
     * @param id the stable identifier of the adjustment
     * @param attempt the adjusted attempt
     * @param revision the revision it creates
     * @param priorQuality the grade it replaces, or null
     * @param confirmedQuality the confirmed grade
     * @param adjustmentReason why the grade changed
     * @param actor the professor who confirmed it
     * @param confirmedInstant when it was confirmed
     * @param correction the correction it modifies, or null
     * @param review the cited code review, or null
     * @param waived whether the adjustment waived the failed required minimums
     * @param adjustmentOrigin who appended the revision
     */
    public GradeAdjustmentResponse(UUID id, String attempt, int revision, BigDecimal priorQuality,
            BigDecimal confirmedQuality, String adjustmentReason, String actor, Instant confirmedInstant,
            UUID correction, UUID review, boolean waived, String adjustmentOrigin) {
        this(id, attempt, revision, priorQuality, confirmedQuality, adjustmentReason, actor, confirmedInstant,
                correction, review, waived, adjustmentOrigin, null, null, null);
    }

    /**
     * Maps a stored adjustment to its answer.
     * @param adjustment the adjustment
     * @return the answer
     */
    public static GradeAdjustmentResponse from(GradeAdjustment adjustment) {
        if (!adjustment.criteriaRevision()) {
            return new GradeAdjustmentResponse(adjustment.adjustmentId(), adjustment.attemptId(),
                    adjustment.gradeRevision(), adjustment.previousQuality(), adjustment.quality(), adjustment.reason(),
                    adjustment.performedBy(), adjustment.confirmedAt(), adjustment.correctionId(),
                    adjustment.codeReviewId(), adjustment.minimumsWaived(), adjustment.origin().name());
        }
        List<GradeAdjustmentCriterionResponse> rows = adjustment.criteria().stream()
                .map(GradeAdjustmentCriterionResponse::from)
                .toList();
        return new GradeAdjustmentResponse(adjustment.adjustmentId(), adjustment.attemptId(),
                adjustment.gradeRevision(), adjustment.previousQuality(), adjustment.quality(), adjustment.reason(),
                adjustment.performedBy(), adjustment.confirmedAt(), adjustment.correctionId(),
                adjustment.codeReviewId(), adjustment.minimumsWaived(), adjustment.origin().name(),
                adjustment.requiredMinimumsMet(), Boolean.TRUE, rows);
    }
}
