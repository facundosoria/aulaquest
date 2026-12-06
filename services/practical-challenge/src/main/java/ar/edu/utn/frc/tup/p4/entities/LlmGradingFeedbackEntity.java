package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Stable logical feedback identity; publishing a teacher draft updates this same student-visible aggregate. */
@Entity
@Table(name = "llm_grading_feedback")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class LlmGradingFeedbackEntity {

    /** Fixed length of the UUID identifiers of this domain. */
    private static final int ID_LENGTH = 36;
    /** Length of the stored review verdict. */
    private static final int REVIEW_VERDICT_LENGTH = 16;

    /** Digits of a grade on the platform scale. */
    private static final int GRADE_PRECISION = 5;
    /** Stable identity: original legacy inference or global plan publication. */
    @Id
    @Column(name = "feedback_id", updatable = false)
    private UUID id;
    /** One initial automatic feedback per attempt; serialization uses the attempt row lock. */
    @Column(name = "attempt_id", nullable = false, unique = true, updatable = false, length = ID_LENGTH)
    private String attemptId;
    /** Actual global publication owner; absent for legacy inference feedback. */
    @Column(name = "plan_run_id", updatable = false)
    private UUID planRunId;
    /** Exact Practical-calculated score; feedback edits do not silently change the grade. */
    @Column(nullable = false, updatable = false, precision = GRADE_PRECISION, scale = 2)
    private BigDecimal grade;
    /** Exact numeric criterion contributions, without private prompt data. */
    @Column(name = "grade_details", nullable = false, updatable = false, columnDefinition = "text")
    private String gradeDetails;
    /** Effective published summary and comments, never a private draft. */
    @Column(name = "published_content", nullable = false, columnDefinition = "text")
    private String publishedContent;
    /** Compare-and-publish boundary for concurrent teacher drafts. */
    @Column(nullable = false)
    private int revision;
    /** Teacher feedback authority survives any later automated replay. */
    @Column(name = "teacher_modified", nullable = false)
    private boolean teacherModified;
    /** Verdict of the independent review that authorised this publication. */
    @Column(name = "review_verdict", length = REVIEW_VERDICT_LENGTH)
    private String reviewVerdict;

    /** Short reason of that verdict, safe to audit. */
    @Column(name = "review_reason", columnDefinition = "text")
    private String reviewReason;

    /** Instant of the review. */
    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    /** Latest publication time, used to restart private-input retention. */
    @Column(name = "published_at", nullable = false)
    private Instant publishedAt;

    /**
     * Creates an automatic academic publication after independent safety review.
     * @param inferenceId stable feedback identity, equal to the inference identity
     * @param attempt owning attempt
     * @param score exact Practical-calculated grade
     * @param details numeric contribution audit
     * @param content published guidance
     * @param now publication instant
     */
    public LlmGradingFeedbackEntity(UUID inferenceId, String attempt, BigDecimal score, String details, String content, Instant now) {
        id = inferenceId;
        attemptId = attempt;
        grade = score;
        gradeDetails = details;
        publishedContent = content;
        revision = 1;
        publishedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Creates global feedback without inventing an inference to satisfy legacy ownership.
     * @param run actual original plan run
     * @param score global grade
     * @param details complete global numeric audit
     * @param content safe published content
     * @param now publication instant
     * @return stable global feedback owner
     */
    public static LlmGradingFeedbackEntity forPlan(GradingPlanRunEntity run, BigDecimal score,
            String details, String content, Instant now) {
        var value = new LlmGradingFeedbackEntity(run.getId(), run.getAttemptId(), score, details, content, now);
        value.planRunId = run.getId();
        return value;
    }

    /**
     * Applies one private teacher draft atomically without allocating another logical feedback.
     * @param content published content after the amendment
     * @param now publication instant
     */
    public void publishTeacherContent(String content, Instant now) {
        publishedContent = content;
        revision = Math.incrementExact(revision);
        teacherModified = true;
        publishedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Replaces the published content with a refreshed version of the same automatic feedback, such as the one that
     * carries the criterion that was still pending at publication. The publication instant and the teacher
     * ownership do not change, only the revision.
     * @param content refreshed published content
     */
    public void refreshPublishedContent(String content) {
        publishedContent = content;
        revision = Math.incrementExact(revision);
    }

    /**
     * Records the independent review that authorised this publication, for audit only.
     * @param verdict APPROVED or REJECTED as reported by the gate
     * @param reason short reason, safe to store
     * @param now review instant
     */
    public void recordReview(String verdict, String reason, Instant now) {
        this.reviewVerdict = verdict;
        this.reviewReason = reason;
        this.reviewedAt = now.truncatedTo(ChronoUnit.MICROS);
    }
}
