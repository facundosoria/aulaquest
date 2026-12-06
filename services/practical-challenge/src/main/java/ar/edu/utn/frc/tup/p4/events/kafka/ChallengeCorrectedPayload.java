package ar.edu.utn.frc.tup.p4.events.kafka;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Payload of the event that tells Motor an attempt has its final correction
 * ({@code CHALLENGE_CORRECTED}, the grade-ready event). It is lean on
 * purpose: Motor only works with the quality, and it resolves the student
 * from the attempt.
 * @param attemptId the attempt that was corrected
 * @param quality the overall quality, or {@code null} if there is none (the solution did not compile, or the
 *        correction was given up)
 * @param status the final status of the correction: {@code COMPLETED}, {@code NO_COMPILE} or {@code ERROR}
 * @param correctionId the exact correction that originated {@code quality} and {@code status}; an attempt can
 *        have several corrections (a re-correction creates a new row), so Motor uses it to read the pinned
 *        correction. {@code null} only in events stored before this field existed
 * @param criteria the original breakdown of a {@code COMPLETED} LLM rubric or global plan, from which Motor
 *        recalculates the quality; {@code null} for every other correction, kept as an explicit null so the
 *        payload always has the same shape
 * @param requiredMinimumsMet original global plan fact: whether every configured minimum was met.
 *        {@code null} for a legacy correction without a plan, and then the key is omitted so Motor keeps
 *        its previous behavior instead of reading an explicit null
 * @param courseId institutional course from the persisted challenge, null when unavailable
 * @param courseCohortId cohort from the persisted attempt or challenge, null when unavailable
 * @param studentId persisted student identity, null when unavailable
 * @param challengeId Engine challenge identity, null when unavailable
 * @param feedbackLanguage normalized feedback language ({@code es|en|pt}), null when unavailable or legacy
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record ChallengeCorrectedPayload(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("quality") BigDecimal quality,
        @JsonProperty("status") String status,
        @JsonProperty("correction_id") UUID correctionId,
        @JsonProperty("criteria") List<CorrectedCriterion> criteria,
        @JsonProperty("required_minimums_met")
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean requiredMinimumsMet,
        @JsonProperty("course_id") String courseId,
        @JsonProperty("course_cohort_id") String courseCohortId,
        @JsonProperty("student_id") String studentId,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("feedback_language") String feedbackLanguage) {

    /**
     * Retains the original canonical shape for existing internal callers.
     * @param attempt attempt identity
     * @param grade original grade
     * @param finalStatus correction status
     * @param correction correction identity
     * @param breakdown rubric facts
     * @param minimumsMet original minimum constraint
     */
    public ChallengeCorrectedPayload(String attempt, BigDecimal grade, String finalStatus, UUID correction,
            List<CorrectedCriterion> breakdown, Boolean minimumsMet) {
        this(attempt, grade, finalStatus, correction, breakdown, minimumsMet, null, null, null, null, null);
    }

    /**
     * Copies the breakdown so a published payload cannot change after it is stored, and leaves the
     * plan fact untouched: it is a boxed flag whose absence is meaningful.
     * @param attemptId the attempt that was corrected
     * @param quality the overall quality, or {@code null} if there is none
     * @param status the final status of the correction
     * @param correctionId the exact correction, or {@code null}
     * @param criteria the per-criterion breakdown, or {@code null}
     * @param requiredMinimumsMet the original plan fact, or {@code null} when there is no plan
     */
    public ChallengeCorrectedPayload {
        if (criteria != null) {
            criteria = List.copyOf(criteria);
        }
    }

    /**
     * Correction without a per-criterion breakdown and without an original plan fact: every status of
     * the internal engine, and the errors and compilation failures of any evaluator.
     * @param attempt the attempt that was corrected
     * @param grade the overall quality, or {@code null} if there is none
     * @param finalStatus the final status of the correction
     * @param correction the exact correction, or {@code null}
     */
    public ChallengeCorrectedPayload(String attempt, BigDecimal grade, String finalStatus, UUID correction) {
        this(attempt, grade, finalStatus, correction, null, null);
    }

    /**
     * Compatibility constructor without correction id, kept only for tests and
     * for events created before {@code correction_id} existed. Production code
     * must always carry the id.
     * @param attempt the attempt that was corrected
     * @param grade the overall quality, or {@code null} if there is none
     * @param finalStatus the final status of the correction
     */
    public ChallengeCorrectedPayload(String attempt, BigDecimal grade, String finalStatus) {
        this(attempt, grade, finalStatus, null, null, null);
    }

    /**
     * Correction with its identity but without an original plan constraint.
     * @param attempt the attempt that was corrected
     * @param grade the overall quality, or {@code null} if there is none
     * @param finalStatus the final status of the correction
     * @param correction the exact correction that produced the grade
     * @param breakdown the per-criterion breakdown, or {@code null}
     */
    public ChallengeCorrectedPayload(String attempt, BigDecimal grade, String finalStatus, UUID correction,
            List<CorrectedCriterion> breakdown) {
        this(attempt, grade, finalStatus, correction, breakdown, null);
    }

    /**
     * Correction that also carries the original plan fact, without a per-criterion breakdown.
     * @param attempt the attempt that was corrected
     * @param grade the overall quality, or {@code null} if there is none
     * @param finalStatus the final status of the correction
     * @param correction the exact correction that produced the grade
     * @param minimumsMet whether every configured original minimum was met, or {@code null} if there is no plan
     */
    public ChallengeCorrectedPayload(String attempt, BigDecimal grade, String finalStatus, UUID correction,
            Boolean minimumsMet) {
        this(attempt, grade, finalStatus, correction, null, minimumsMet);
    }
}
