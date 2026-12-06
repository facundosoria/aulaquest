package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityReason;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable history entry of the teacher Git credential feature. Metadata is
 * snapshotted at occurrence: no secret, hash, pack, ref, body, IP or user agent
 * is ever stored.
 */
@Entity
@Table(name = "teacher_git_credential_activity",
        indexes = {
                @Index(name = "ix_teacher_git_credential_activity_owner",
                        columnList = "organization_id, owner_user_id, occurred_at, event_id"),
                @Index(name = "ix_teacher_git_credential_activity_authorization",
                        columnList = "authorization_id"),
                @Index(name = "ix_teacher_git_credential_activity_group",
                        columnList = "group_id")})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitCredentialActivityEntity {

    /** Length of the owner identifier column. */
    private static final int OWNER_ID_LENGTH = 255;

    /** Length of the challenge identifier column. */
    private static final int CHALLENGE_ID_LENGTH = 36;

    /** Length of the device label column. */
    private static final int DEVICE_LABEL_LENGTH = 255;

    /** Length of the group name snapshot column. */
    private static final int GROUP_NAME_LENGTH = 80;

    /** Length of an enum column. */
    private static final int ENUM_LENGTH = 32;

    /** Generated identifier of the event. */
    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** Authoritative organization of the binding the event belongs to. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Professor that owns the credential or group. */
    @Column(name = "owner_user_id", nullable = false, updatable = false, length = OWNER_ID_LENGTH)
    private String ownerUserId;

    /** Moment the action occurred. */
    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    /** Credential the event belongs to, null for group-level events. */
    @Column(name = "authorization_id", updatable = false)
    private UUID authorizationId;

    /** Challenge snapshot, null for group-level events. */
    @Column(name = "challenge_id", updatable = false, length = CHALLENGE_ID_LENGTH)
    private String challengeId;

    /** Device label snapshot, null for group-level events. */
    @Column(name = "device_label", updatable = false, length = DEVICE_LABEL_LENGTH)
    private String deviceLabel;

    /** Group the credential belonged to, null when ungrouped. */
    @Column(name = "group_id", updatable = false)
    private UUID groupId;

    /** Group name snapshot at occurrence. */
    @Column(name = "group_name", updatable = false, length = GROUP_NAME_LENGTH)
    private String groupName;

    /** Action that occurred. */
    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, updatable = false, length = ENUM_LENGTH)
    private TeacherGitActivityAction action;

    /** Observed result. */
    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, updatable = false, length = ENUM_LENGTH)
    private TeacherGitActivityOutcome outcome;

    /** Closed refusal reason, null on success. */
    @Enumerated(EnumType.STRING)
    @Column(name = "reason_code", updatable = false, length = ENUM_LENGTH)
    private TeacherGitActivityReason reasonCode;

    /** JSON array of field changes; empty for Git and non-edit actions. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "changes", nullable = false, updatable = false)
    private String changes;
}
