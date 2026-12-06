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
 * JPA entity mapped to the post_comments table.
 */
@Entity
@Table(name = "post_comments")
@Getter
@Setter
@NoArgsConstructor
public class PostCommentEntity {

    /** Unique identifier of the comment. */
    @Id
    private UUID id;

    /** Cohort to which this comment belongs. */
    @Column(name = "cohort_id", nullable = false)
    private UUID cohortId;

    /** Parent post identifier. */
    @Column(name = "post_id", nullable = false)
    private UUID postId;

    /** Parent answer identifier if placed on an answer, or null. */
    @Column(name = "answer_id")
    private UUID answerId;

    /** Author user identifier. */
    @Column(name = "author_user_id", nullable = false)
    private UUID authorUserId;

    /** Maximum character length for comment content text. */
    public static final int MAX_CONTENT_LENGTH = 1000;

    /** Content text of the comment. */
    @Column(name = "content_text", nullable = false, length = MAX_CONTENT_LENGTH)
    private String contentText;

    /** MARKDOWN for new comments, TEXT for those written before formats. */
    @Column(name = "content_format", nullable = false)
    private String contentFormat = "MARKDOWN";

    /** Whether comment is hidden by moderation. */
    @Column(name = "is_hidden", nullable = false)
    private boolean isHidden;

    /** Soft delete flag. */
    @Column(name = "is_deleted", nullable = false)
    private boolean isDeleted;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
