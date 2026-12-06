package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** Insert-only internal audit snapshots; revisions do not become separate visible feedback items. */
@Entity
@Table(name = "llm_grading_feedback_revisions", uniqueConstraints = @UniqueConstraint(columnNames = {"feedback_id", "revision"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class LlmGradingFeedbackRevisionEntity {

    /** Maximum length of an authenticated reviewer identity. */
    private static final int REVIEWER_LENGTH = 64;
    /** Internal audit identity. */
    @Id
    private UUID id;
    /** Stable feedback identity. */
    @Column(name = "feedback_id", nullable = false, updatable = false)
    private UUID feedbackId;
    /** Monotonically increasing publication revision. */
    @Column(nullable = false, updatable = false)
    private int revision;
    /** Teacher author, null for the initial automatic version. */
    @Column(name = "reviewer_id", updatable = false, length = REVIEWER_LENGTH)
    private String reviewerId;
    /** Accepted academic feedback, not a private inference dump. */
    @Column(nullable = false, updatable = false, columnDefinition = "text")
    private String content;
    /** Actual publication timestamp. */
    @Column(name = "published_at", nullable = false, updatable = false)
    private Instant publishedAt;

    /**
     * Captures a publication without exposing it as another review round.
     * @param feedback published feedback
     * @param reviewer publishing teacher, null for the initial automatic version
     */
    public LlmGradingFeedbackRevisionEntity(LlmGradingFeedbackEntity feedback, String reviewer) {
        id = UUID.randomUUID();
        feedbackId = feedback.getId();
        revision = feedback.getRevision();
        reviewerId = reviewer;
        content = feedback.getPublishedContent();
        publishedAt = feedback.getPublishedAt();
    }
}
