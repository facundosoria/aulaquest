package ar.edu.utn.frc.tup.p4.community.posts.entities;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * JPA entity mapped to the posts table.
 */
@Entity
@Table(name = "posts")
@Getter
@Setter
@NoArgsConstructor
public class PostEntity {

    /** Unique identifier of the post. */
    @Id
    private UUID id;

    /** Cohort to which this post belongs. */
    @Column(name = "cohort_id", nullable = false)
    private UUID cohortId;

    /** Forum containing this post. */
    @Column(name = "forum_id", nullable = false)
    private UUID forumId;

    /** Author user identifier. */
    @Column(name = "author_user_id", nullable = false)
    private UUID authorUserId;

    /** Author role when publishing; null on posts that predate the column. */
    @Enumerated(EnumType.STRING)
    @Column(name = "author_role")
    private CommunityRole authorRole;

    /** Post type ('QUESTION' or 'CHALLENGE_RESOLUTION'). */
    @Column(name = "post_type", nullable = false)
    private String postType;

    /** Associated challenge identifier if post is a resolution. */
    @Column(name = "challenge_id")
    private UUID challengeId;

    /** Title of the post. */
    @Column(name = "title", nullable = false)
    private String title;

    /** Markdown content. */
    @Column(name = "content_markdown", nullable = false)
    private String contentMarkdown;

    /** Format of the content: MARKDOWN or HTML. */
    @Column(name = "content_format", nullable = false)
    private String contentFormat = "MARKDOWN";

    /** Post status ('OPEN', 'CLOSED', 'DUPLICATE', 'HIDDEN', 'LOCKED'). */
    @Column(name = "status", nullable = false)
    private String status = "OPEN";

    /** Canonical post identifier if marked as DUPLICATE. */
    @Column(name = "canonical_post_id")
    private UUID canonicalPostId;

    /** Voting score (upvotes - downvotes). */
    @Column(name = "score", nullable = false)
    private int score;

    /** Count of upvotes. */
    @Column(name = "upvotes_count", nullable = false)
    private int upvotesCount;

    /** Count of downvotes. */
    @Column(name = "downvotes_count", nullable = false)
    private int downvotesCount;

    /** Total answers count. */
    @Column(name = "answers_count", nullable = false)
    private int answersCount;

    /** Total views count. */
    @Column(name = "views_count", nullable = false)
    private int viewsCount;

    /** Whether post is featured/pinned. */
    @Column(name = "is_featured", nullable = false)
    private boolean isFeatured;

    /** Official teacher validation seal. */
    @Column(name = "is_teacher_validated", nullable = false)
    private boolean isTeacherValidated;

    /** Logical soft delete flag. */
    @Column(name = "is_deleted", nullable = false)
    private boolean isDeleted;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    /** Last update timestamp. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
