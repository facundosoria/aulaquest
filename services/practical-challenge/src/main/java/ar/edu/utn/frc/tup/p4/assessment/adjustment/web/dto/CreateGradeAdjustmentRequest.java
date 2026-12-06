package ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * A grade adjustment the professor confirms, either as a global grade or as partial criterion/dimension
 * score edits.
 *
 * @param quality the new global grade, 0 to 100 with at most two decimals (must be null when criteria or
 *        dimensions are provided)
 * @param reason why the grade changes (optional for global adjustments; mandatory non-blank when criteria or
 *        dimensions are provided)
 * @param codeReviewId the published code review the grade relies on, optional
 * @param minimumsWaived whether the professor waives the failed required minimums of the attempt, optional
 *        and false when absent
 * @param criteria partial criterion score edits, optional and mutually exclusive with {@code quality} and
 *        {@code dimensions}
 * @param dimensions partial dimension score edits, optional and mutually exclusive with {@code quality} and
 *        {@code criteria}
 * @param expectedRevision the current grade revision the professor decided on, mandatory when {@code criteria}
 *        or {@code dimensions} are provided
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record CreateGradeAdjustmentRequest(
        @JsonProperty("quality") BigDecimal quality,
        @JsonProperty("reason") String reason,
        @JsonProperty("code_review_id") UUID codeReviewId,
        @JsonProperty("minimums_waived") Boolean minimumsWaived,
        @JsonProperty("criteria") List<CriterionEdit> criteria,
        @JsonProperty("dimensions") List<DimensionEdit> dimensions,
        @JsonProperty("expected_revision") Integer expectedRevision) {

    /** Preserves list immutability without failing on null list entries before validation. */
    public CreateGradeAdjustmentRequest {
        if (criteria != null) {
            criteria = Collections.unmodifiableList(new ArrayList<>(criteria));
        }
        if (dimensions != null) {
            dimensions = Collections.unmodifiableList(new ArrayList<>(dimensions));
        }
    }

    /**
     * Compatibility constructor for global grade adjustments without criteria, dimensions, or expected revision.
     *
     * @param globalQuality the new global grade
     * @param adjustmentReason why the grade changes
     * @param reviewId the cited published code review, or null
     * @param waived whether failed required minimums are waived, or null
     */
    public CreateGradeAdjustmentRequest(BigDecimal globalQuality, String adjustmentReason, UUID reviewId,
            Boolean waived) {
        this(globalQuality, adjustmentReason, reviewId, waived, null, null, null);
    }

    /**
     * One criterion score edit in a grade adjustment request.
     *
     * @param criterionId stable identifier of the criterion
     * @param score new percentage score (0 to 100, at most 2 decimals)
     */
    public record CriterionEdit(
            @JsonProperty("criterion_id") String criterionId,
            @JsonProperty("score") BigDecimal score) {
    }

    /**
     * One dimension score edit in a grade adjustment request.
     *
     * @param dimension dimension name (e.g., {@code CORRECTNESS}, {@code STYLE})
     * @param score new percentage score (0 to 100, at most 2 decimals)
     */
    public record DimensionEdit(
            @JsonProperty("dimension") String dimension,
            @JsonProperty("score") BigDecimal score) {
    }
}
