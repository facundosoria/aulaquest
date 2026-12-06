package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Accepted safe private component; never an academic correction or student DTO. */
@Entity
@Table(name = "grading_plan_llm_results")
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanLlmResultEntity {
    /** Original independently owned operation, not a publication identity. */
    @Id
    @Column(name = "operation_id", nullable = false, updatable = false)
    private UUID id;
    /** Original accepted integer measurement, without global weighting. */
    @Column(nullable = false, updatable = false)
    private int score;
    /** Safe summary/explanations/comments only, never private prompts. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "feedback_content", nullable = false, updatable = false)
    private String feedbackContent;
    /** Independent safety audit; rejected comments are not retained here. */
    @Column(name = "approved_comment_count", nullable = false, updatable = false)
    private int approvedCommentCount;
    /** Acceptance instant, not retention finality. */
    @Column(name = "accepted_at", nullable = false, updatable = false)
    private Instant acceptedAt;

    /**
     * Captures reviewed content inside the original operation's acceptance transaction.
     * @param operation original operation
     * @param accepted original score
     * @param content independently reviewed content
     * @param comments approved optional comment count
     * @param now acceptance instant
     */
    public GradingPlanLlmResultEntity(UUID operation, int accepted, String content, int comments, Instant now) {
        id = operation;
        score = accepted;
        feedbackContent = content;
        approvedCommentCount = comments;
        acceptedAt = now.truncatedTo(ChronoUnit.MICROS);
    }
}
