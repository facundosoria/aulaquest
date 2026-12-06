package ar.edu.utn.frc.tup.p4.community.agentnotes.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * JPA entity mapped to the post_agent_notes table (D19).
 */
@Entity
@Table(name = "post_agent_notes")
@Getter
@Setter
@NoArgsConstructor
public class PostAgentNoteEntity {

    /** Note waiting for the answer of llm-service. */
    public static final String STATUS_PENDING = "PENDING";

    /** Identifier of the note, also the request_id sent to llm-service. */
    @Id
    private UUID id;

    /** Cohort the thread belongs to. */
    @Column(name = "cohort_id", nullable = false)
    private UUID cohortId;

    /** Thread the note is shown in. */
    @Column(name = "post_id", nullable = false)
    private UUID postId;

    /** Answer that mentioned, or that holds the mentioning comment; null otherwise. */
    @Column(name = "answer_id")
    private UUID answerId;

    /** Comment that mentioned, or null. */
    @Column(name = "comment_id")
    private UUID commentId;

    /** Kind of message that mentioned: POST, ANSWER or COMMENT. */
    @Column(name = "trigger_type", nullable = false)
    private String triggerType;

    /** Post, answer or comment that mentioned. */
    @Column(name = "trigger_id", nullable = false)
    private UUID triggerId;

    /** User that wrote the mention. */
    @Column(name = "requested_by_user_id", nullable = false)
    private UUID requestedByUserId;

    /** Note status: PENDING, READY, BLOCKED, DISCARDED, LIMITED or FAILED. */
    @Column(name = "status", nullable = false)
    private String status;

    /** Markdown written by the agent, or null. */
    @Column(name = "reply_markdown")
    private String replyMarkdown;

    /** Sources of the reply as a JSON array, or null. */
    @Column(name = "citations")
    @JdbcTypeCode(SqlTypes.JSON)
    private String citations;

    /** Whether moderation hid the note. */
    @Column(name = "is_hidden", nullable = false)
    private boolean isHidden;

    /** Soft delete flag. */
    @Column(name = "is_deleted", nullable = false)
    private boolean isDeleted;

    /** True when stored LIMITED by the per-thread rate limit (never sent, not counted). */
    @Column(name = "is_rate_limited", nullable = false)
    private boolean isRateLimited;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Last update timestamp. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
