package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Durable AI usage evaluation fact reported by Tema 05 for one attempt.
 *
 * <p>One row per original Tema 07 event identity ({@code source_event_id}), so repeated deliveries
 * deduplicate and a deferred event never overwrites an already stored terminal result. The
 * effective state of an attempt derives from its rows: any terminal row wins over pending ones.
 */
@Entity
@Table(name = "attempt_ai_evaluation")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptAiEvaluationEntity {

    /** Original Tema 07 event identity, the deduplication key. */
    @Id
    @Column(name = "source_event_id", nullable = false)
    private UUID sourceEventId;

    /** Attempt this evaluation belongs to. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    /** Original Tema 07 result type. */
    @Column(name = "source_event_type", nullable = false)
    private String sourceEventType;

    /** Tutor rubric score in [0..100], only for calculated results. */
    @Column(name = "score")
    private Integer score;

    /** Rubric version behind a calculated score. */
    @Column(name = "rubric_version_id")
    private UUID rubricVersionId;

    /** Course cohort from the source event, checked against the attempt. */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Learner from the source event, checked against the attempt. */
    @Column(name = "learner_id", nullable = false)
    private UUID learnerId;

    /** Moment Tema 07 produced the evaluation. */
    @Column(name = "occurred_at")
    private LocalDateTime occurredAt;

    /** Server-side reception timestamp. */
    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;

    /** Terminal explanation for non-evaluated or exhausted results. */
    @Column(name = "reason")
    private String reason;

    /** Next retry instant for deferred results. */
    @Column(name = "retry_from")
    private LocalDateTime retryFrom;

    /** Evaluation attempts consumed when retries are exhausted. */
    @Column(name = "attempt_count")
    private Integer attemptCount;
}
