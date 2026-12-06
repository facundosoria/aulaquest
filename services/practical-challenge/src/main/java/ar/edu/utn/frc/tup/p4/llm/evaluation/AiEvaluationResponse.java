package ar.edu.utn.frc.tup.p4.llm.evaluation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Learner-safe evaluation, without transcripts or evaluator internals.
 * @param attemptId evaluated attempt
 * @param courseCohortId retained course cohort
 * @param score original AI-use score, from zero to one hundred
 * @param currentScore unavailable in the original event projection; always null
 * @param rubricVersionId version used for the original evaluation
 * @param rubricKind rubric family of the original evaluation, as validated on the stored payload
 * @param evaluatedAt original publication time
 * @param dimensions original criterion scores and explanations
 * @param status DONE with a grade, NOT_EVALUATED when T07 ended without one, PENDING while it is not ready,
 *               UNDER_REVIEW while a doubtful grade is held for the teacher
 * @param notEvaluatedReason why there is no grade (for example NO_CHAT); null unless NOT_EVALUATED
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record AiEvaluationResponse(@JsonProperty("attempt_id") UUID attemptId,
        @JsonProperty("course_cohort_id") UUID courseCohortId, @JsonProperty("score") Integer score,
        @Schema(nullable = true, description = "Not provided by the original evaluator event")
        @JsonProperty("current_score") Integer currentScore,
        @JsonProperty("rubric_version_id") UUID rubricVersionId,
        @Schema(description = "Rubric family of the original evaluation: DEFAULT_INSTITUTIONAL (five fixed keys) "
                + "or MODULAR_CUSTOM (teacher-authored free keys)",
                allowableValues = {"DEFAULT_INSTITUTIONAL", "MODULAR_CUSTOM"})
        @JsonProperty("rubric_kind") String rubricKind,
        @JsonProperty("evaluated_at") Instant evaluatedAt, @JsonProperty("dimensions") List<Dimension> dimensions,
        @Schema(description = "DONE (graded), NOT_EVALUATED (ended without a grade, see not_evaluated_reason) or "
                + "PENDING (not ready yet) or UNDER_REVIEW (the grade is held for teacher review). "
                + "Without DONE the score, rubric and dimensions are empty.",
                allowableValues = {"DONE", "NOT_EVALUATED", "PENDING", "UNDER_REVIEW"})
        @JsonProperty("status") String status,
        @Schema(nullable = true, description = "Reason code of a NOT_EVALUATED result: NO_CHAT and "
                + "NO_USABLE_TUTOR_RESPONSE (from the evaluator), AI_NOT_ALLOWED (the attempt did not allow the AI), "
                + "EVALUATION_FAILED (the evaluator gave up) or EVALUATION_TIMED_OUT (it never answered)")
        @JsonProperty("not_evaluated_reason") String notEvaluatedReason) {

    /** Status of an evaluation with a grade. */
    public static final String DONE = "DONE";

    /** Status of an evaluation that ended without a grade. */
    public static final String NOT_EVALUATED = "NOT_EVALUATED";

    /** Status of an evaluation that is not ready yet. */
    public static final String PENDING = "PENDING";

    /** Status of an evaluation held for teacher review: no grade is shown. */
    public static final String UNDER_REVIEW = "UNDER_REVIEW";

    /** The attempt did not allow the AI, so there is nothing to evaluate. */
    public static final String REASON_AI_NOT_ALLOWED = "AI_NOT_ALLOWED";

    /** The evaluator exhausted its retries without a grade. */
    public static final String REASON_EVALUATION_FAILED = "EVALUATION_FAILED";

    /** The evaluation stayed pending longer than the configured timeout. */
    public static final String REASON_EVALUATION_TIMED_OUT = "EVALUATION_TIMED_OUT";

    /**
     * Creates the response of an evaluation without a grade: no score, rubric, date or dimensions.
     * @param attemptId evaluated attempt
     * @param courseCohortId retained course cohort
     * @param status NOT_EVALUATED, PENDING or UNDER_REVIEW
     * @param notEvaluatedReason reason code of a NOT_EVALUATED result, or null
     * @return the response
     */
    public static AiEvaluationResponse withoutGrade(UUID attemptId, UUID courseCohortId, String status,
            String notEvaluatedReason) {
        return new AiEvaluationResponse(attemptId, courseCohortId, null, null, null, null, null, List.of(), status,
                notEvaluatedReason);
    }

    /**
     * One original criterion, not a reconstructed teacher correction.
     * @param key criterion identifier
     * @param label criterion key used as a fallback when the event has no label
     * @param weight unavailable in the event; null, never an inferred percentage
     * @param score criterion score, from zero to one hundred
     * @param justification published explanation, when available
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Dimension(@JsonProperty("key") String key, @JsonProperty("label") String label,
            @Schema(nullable = true, description = "Unknown: evaluator events do not publish rubric weights")
            @JsonProperty("weight") BigDecimal weight, @JsonProperty("score") Integer score,
            @JsonProperty("justification") String justification) {
    }
}
