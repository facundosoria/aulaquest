package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * The stored correction of an attempt, as the student or the professor reads
 * it. It reuses the shape of {@link EvaluationResponse} and never carries the
 * tests or their expected output; the evidence behind a dimension is filtered
 * by {@link DimensionEvidence}, which has no field for them.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@SuppressWarnings("PMD.CommentSize")
public class CorrectionResponse {

    /** Identifier of the stored correction selected for this response. */
    @JsonProperty("correction_id")
    private java.util.UUID correctionId;

    /** Identifier of the challenge owning this attempt. */
    @JsonProperty("challenge_id")
    private String challengeId;

    /**
     * The row id of the variant the attempt was drawn to; equals challenge_id
     * when the challenge has no pool.
     */
    @JsonProperty("variant_id")
    private String variantId;

    /**
     * Id of the attempt the correction belongs to.
     */
    @JsonProperty("attempt_id")
    private String attemptId;

    /**
     * Outcome of the correction; {@code PARTIAL_PENDING} while in process.
     */
    private EngineResultStatus status;

    /**
     * Suggested pass/fail reading; null while it is not known.
     */
    private String verdict;

    /**
     * Internal technical quality, 0-100. Null when ungraded or when the result is
     * a published LLM evaluation, whose grade is kept separately in gradingFeedback.
     */
    private BigDecimal quality;

    /**
     * Why the correction was not a plain success; null otherwise.
     */
    private CorrectionReason reason;

    /**
     * Student-facing feedback, one entry per line; null while the correction is
     * pending or when an older correction stored none.
     */
    private List<String> feedback;

    /**
     * The feedback with its structure: where each item comes from, its
     * severity and, when it can, the file, method and line it points at.
     * Same order as {@link #feedback}; null while the correction is pending or
     * when an older correction stored none. Never carries an expected value.
     */
    @JsonProperty("feedback_items")
    private List<FeedbackItem> feedbackItems;

    /**
     * Weighted result of every dimension, each with its student-safe evidence.
     */
    private List<EvaluationResponse.DimensionResponse> dimensions;

    /**
     * Deterministic refactoring evidence, absent for other modalities.
     */
    private Object refactoring;

    /**
     * Version of the internal evaluation profile; null for a published LLM result.
     */
    @JsonProperty("profile_version")
    @Builder.Default
    private Integer profileVersion = 0;

    /**
     * The rubric the correction was scored with, read from the profile linked
     * to it and not from the challenge's current rubric; null when it cannot
     * be rebuilt, and absent from the summary.
     */
    private CorrectionRubricResponse rubric;

    /**
     * Version of the engine that produced the correction.
     */
    @JsonProperty("engine_version")
    private String engineVersion;

    /**
     * Commit of the delivery that was evaluated; null while not frozen.
     */
    @JsonProperty("submitted_sha")
    private String submittedSha;

    /**
     * Commit of the challenge content the attempt was made against. Only the
     * challenge creator receives it, like the other content references.
     */
    @JsonProperty("challenge_version_sha")
    private String challengeVersionSha;

    /**
     * Internal correction creation time, or latest publication time for stable LLM feedback.
     */
    @JsonProperty("evaluated_at")
    private Instant evaluatedAt;

    /** Published evaluator grade and guidance, separate from internal technical quality and Motor's academic grade. */
    @JsonProperty("grading_feedback")
    private GradingFeedbackResponse gradingFeedback;
    /** Which key graded the attempt; only a teacher receives it, never the student. */
    @JsonProperty("graded_with")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private GradingPlanViews.GradedWith gradedWith;
    /** Original global breakdown; absent for legacy corrections. */
    @JsonProperty("grading_plan")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private GradingPlanViews.Result gradingPlan;

    /**
     * Original plan fact: whether every configured criterion minimum was met.
     * Absent for a legacy correction without a plan, so the Motor keeps its previous
     * behavior instead of reading an explicit null.
     */
    @JsonProperty("required_minimums_met")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Boolean requiredMinimumsMet;

    /** Required criteria that failed, with their measured score and threshold when available. */
    @JsonProperty("failed_criteria")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private List<FailedCriterionResponse> failedCriteria;

    /**
     * Revision of the grade the Motor must use: 1 for the automatic
     * correction, or the revision of the newest grade adjustment. Only
     * the latest correction read by a non-student caller (the Motor or a
     * professor) fills it; a student never receives it.
     */
    @JsonProperty("grade_revision")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer gradeRevision;

    /**
     * Audit id of the newest grade adjustment, the one the Motor
     * deduplicates on. Null when the attempt has no adjustment, and absent
     * for a student, as {@link #gradeRevision}.
     */
    @JsonProperty("audit_id")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private java.util.UUID auditId;

    /**
     * Why the newest adjustment changed the grade. Null without an
     * adjustment; never sent to a student.
     */
    @JsonProperty("reason_for_adjustment")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String reasonForAdjustment;

    /**
     * Professor who confirmed the newest adjustment. Null without an
     * adjustment; never sent to a student.
     */
    @JsonProperty("performed_by_user_id")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String performedByUserId;

    /**
     * When the professor confirmed the newest adjustment. Null without an
     * adjustment; never sent to a student.
     */
    @JsonProperty("rectified_at")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Instant rectifiedAt;

    /**
     * Grade of the revision in {@link #gradeRevision}: the confirmed grade
     * of the newest adjustment, or the {@link #quality} of the correction
     * when there is none; 0.00 when a final correction closed without
     * quality (NO_COMPILE). Null while the correction is pending, and absent
     * for a student, as {@link #gradeRevision}.
     */
    @JsonProperty("final_quality")
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private BigDecimal finalQuality;
}
