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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * JPA entity representing an immutable entry in moderation_audit_logs.
 */
@Entity
@Table(name = "moderation_audit_logs")
@Getter
@Setter
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ModerationAuditLogEntity {

    /** Action identifier for editing tags on third-party content. */
    public static final String ACTION_EDIT_TAGS = "EDIT_TAGS";

    /** Action identifier for editing title on third-party content. */
    public static final String ACTION_EDIT_TITLE = "EDIT_TITLE";

    /** Action identifier for editing body content on third-party content. */
    public static final String ACTION_EDIT_BODY = "EDIT_BODY";

    /** Action identifier for hiding content. */
    public static final String ACTION_HIDE_CONTENT = "HIDE_CONTENT";

    /** Action identifier for restoring hidden content. */
    public static final String ACTION_RESTORE_CONTENT = "RESTORE_CONTENT";

    /** Action recorded when a question is marked as a duplicate. */
    public static final String ACTION_MARK_DUPLICATE = "MARK_DUPLICATE";

    /** Action identifier for featuring or unfeaturing a post. */
    public static final String ACTION_FEATURE_POST = "FEATURE_POST";

    /** Action identifier for closing a post. */
    public static final String ACTION_CLOSE_POST = "CLOSE_POST";

    /** Action identifier for reopening a closed post. */
    public static final String ACTION_REOPEN_POST = "REOPEN_POST";

    /** Action identifier for locking a post. */
    public static final String ACTION_LOCK_POST = "LOCK_POST";

    /** Action identifier for unlocking a locked post. */
    public static final String ACTION_UNLOCK_POST = "UNLOCK_POST";

    /** Action recorded when a moderator dismisses a content report. */
    public static final String ACTION_DISMISS_REPORT = "DISMISS_REPORT";

    /** Action identifier for archiving a community. */
    public static final String ACTION_ARCHIVE_COMMUNITY = "ARCHIVE_COMMUNITY";

    /** Action identifier for reactivating an archived community. */
    public static final String ACTION_REACTIVATE_COMMUNITY = "REACTIVATE_COMMUNITY";

    /** Action identifier for reprovisioning a cohort community. */
    public static final String ACTION_REPROVISION_COMMUNITY = "REPROVISION_COMMUNITY";

    /** Target type identifier for cohort community. */
    public static final String TARGET_TYPE_COMMUNITY = "COMMUNITY";

    /** Unique identifier of the audit log record. */
    @Id
    private UUID id;

    /** Cohort community where the moderated action occurred. */
    @Column(name = "cohort_id", nullable = false)
    private UUID cohortId;

    /** User identifier of the moderator who executed the action. */
    @Column(name = "moderator_user_id", nullable = false)
    private UUID moderatorUserId;

    /** System role claim of the moderator (e.g. STUDENT, PROFESSOR, ADMIN, GESTOR). */
    @Column(name = "moderator_system_role", nullable = false)
    private String moderatorSystemRole;

    /** Flag indicating if the moderator acted under a cohort student moderator delegation. */
    @Column(name = "is_cohort_moderator_delegation", nullable = false)
    private boolean isCohortModeratorDelegation;

    /** Moderation action executed. */
    @Column(name = "action", nullable = false)
    private String action;

    /** Kind of content target (e.g. 'POST', 'ANSWER', 'COMMENT'). */
    @Column(name = "target_type", nullable = false)
    private String targetType;

    /** Identifier of the target entity. */
    @Column(name = "target_id", nullable = false)
    private UUID targetId;

    /** Mandatory reason for the moderation intervention. */
    @Column(name = "reason", nullable = false)
    private String reason;

    /** JSONB details capturing before/after states. */
    @Column(name = "details")
    @JdbcTypeCode(SqlTypes.JSON)
    private String details;

    /** Instant when the action was recorded. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
