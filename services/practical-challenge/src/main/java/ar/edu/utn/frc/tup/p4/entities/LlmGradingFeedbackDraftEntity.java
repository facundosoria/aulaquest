package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** Private per-teacher working copy; student-facing reads never load this table. */
@Entity
@Table(name = "llm_grading_feedback_drafts", uniqueConstraints = @UniqueConstraint(columnNames = {"feedback_id", "reviewer_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class LlmGradingFeedbackDraftEntity {

    /** Maximum length of an authenticated reviewer identity. */
    private static final int REVIEWER_LENGTH = 64;
    /** Internal draft identity, not a separate published review. */
    @Id
    private UUID id;
    /** Stable automatic feedback being edited. */
    @Column(name = "feedback_id", nullable = false, updatable = false)
    private UUID feedbackId;
    /** Only this authorized professor can read or change the draft. */
    @Column(name = "reviewer_id", nullable = false, updatable = false, length = REVIEWER_LENGTH)
    private String reviewerId;
    /** Published revision copied when editing began; stale drafts cannot overwrite newer teacher work. */
    @Column(name = "base_revision", nullable = false, updatable = false)
    private int baseRevision;
    /** Full working copy preserves all unchanged automatic/teacher feedback. */
    @Column(nullable = false, columnDefinition = "text")
    private String content;
    /** Latest private save, not a student publication instant. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Creates the teacher working copy of the currently published content.
     * @param feedback stable feedback identity
     * @param reviewer authenticated reviewer
     * @param revision published revision the draft was copied from
     * @param snapshot published content at that revision
     * @param now creation instant
     */
    public LlmGradingFeedbackDraftEntity(UUID feedback, String reviewer, int revision, String snapshot, Instant now) {
        id = UUID.randomUUID();
        feedbackId = feedback;
        reviewerId = reviewer;
        baseRevision = revision;
        content = snapshot;
        updatedAt = now;
    }

    /**
     * Saves privately; published content is intentionally untouched.
     * @param snapshot working content
     * @param now save instant
     */
    public void saveContent(String snapshot, Instant now) {
        content = snapshot;
        updatedAt = now;
    }
}
