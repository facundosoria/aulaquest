package ar.edu.utn.frc.tup.p4.community.posts.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * JPA entity mapped to the post_answers table.
 */
@Entity
@Table(name = "post_answers")
@Getter
@Setter
@NoArgsConstructor
public class PostAnswerEntity {

    /** Unique identifier of the answer. */
    @Id
    private UUID id;

    /** Parent post identifier. */
    @Column(name = "post_id", nullable = false)
    private UUID postId;

    /** Author user identifier. */
    @Column(name = "author_user_id", nullable = false)
    private UUID authorUserId;

    /** Markdown content of the answer. */
    @Column(name = "content_markdown", nullable = false)
    private String contentMarkdown;

    /** Format of the content: MARKDOWN or HTML. */
    @Column(name = "content_format", nullable = false)
    private String contentFormat = "MARKDOWN";

    /** Net voting score (upvotes - downvotes). */
    @Column(name = "score", nullable = false)
    private int score;

    /** Count of upvotes. */
    @Column(name = "upvotes_count", nullable = false)
    private int upvotesCount;

    /** Count of downvotes. */
    @Column(name = "downvotes_count", nullable = false)
    private int downvotesCount;

    /** Whether answer is accepted by question author. */
    @Column(name = "is_accepted", nullable = false)
    private boolean isAccepted;

    /** Official teacher validation seal. */
    @Column(name = "is_teacher_validated", nullable = false)
    private boolean isTeacherValidated;

    /** Whether answer is hidden by moderation. */
    @Column(name = "is_hidden", nullable = false)
    private boolean isHidden;

    /** Soft delete flag. */
    @Column(name = "is_deleted", nullable = false)
    private boolean isDeleted;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    /** Last update timestamp. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
