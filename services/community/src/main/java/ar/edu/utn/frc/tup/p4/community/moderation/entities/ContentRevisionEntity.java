package ar.edu.utn.frc.tup.p4.community.moderation.entities;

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
 * JPA entity of an immutable entry in content_revisions: the state a post, an
 * answer or a comment had before one of its edits.
 */
@Entity
@Table(name = "content_revisions")
@Getter
@Setter
@NoArgsConstructor
public class ContentRevisionEntity {

    /** Unique identifier of the revision. */
    @Id
    private UUID id;

    /** Cohort community the edited content belongs to. */
    @Column(name = "cohort_id", nullable = false)
    private UUID cohortId;

    /** Kind of edited content: POST, ANSWER or COMMENT. */
    @Column(name = "target_type", nullable = false)
    private String targetType;

    /** Identifier of the edited content. */
    @Column(name = "target_id", nullable = false)
    private UUID targetId;

    /** Title before the edit; null for answers and comments. */
    @Column(name = "previous_title")
    private String previousTitle;

    /** Body before the edit. */
    @Column(name = "previous_content", nullable = false)
    private String previousContent;

    /** Format of the body before the edit: MARKDOWN, HTML or TEXT. */
    @Column(name = "previous_content_format", nullable = false)
    private String previousContentFormat = "MARKDOWN";

    /** User who made the edit. */
    @Column(name = "editor_user_id", nullable = false)
    private UUID editorUserId;

    /** Instant the edit was made. */
    @Column(name = "edited_at", nullable = false)
    private Instant editedAt;
}
