package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Private credential group of one professor inside one organization. The group
 * is soft-deleted so credential history keeps a stable reference; a deleted
 * group can never receive new credentials.
 */
@Entity
@Table(name = "teacher_git_credential_group",
        indexes = {
                @Index(name = "ix_teacher_git_credential_group_owner",
                        columnList = "organization_id, owner_user_id, deleted_at"),
                @Index(name = "ix_teacher_git_credential_group_owner_name",
                        columnList = "organization_id, owner_user_id, name")})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitCredentialGroupEntity {

    /** Length of the owner identifier column. */
    private static final int OWNER_ID_LENGTH = 255;

    /** Length of the group name column. */
    private static final int NAME_LENGTH = 80;

    /** Generated identifier of the group. */
    @Id
    @Column(name = "group_id", nullable = false, updatable = false)
    private UUID id;

    /** Authoritative organization that owns the group. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Professor that owns the group. */
    @Column(name = "owner_user_id", nullable = false, updatable = false, length = OWNER_ID_LENGTH)
    private String ownerUserId;

    /** Trimmed display name of the group. */
    @Column(name = "name", nullable = false, length = NAME_LENGTH)
    private String name;

    /** Moment the group was created. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Moment the group was last renamed. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Moment the group was deleted, null while it is live. */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /**
     * Renames the group.
     * @param newName the new trimmed name
     * @param instant moment of the change
     */
    public void rename(String newName, Instant instant) {
        name = newName;
        updatedAt = instant;
    }

    /**
     * Soft-deletes the group.
     * @param instant moment of the deletion
     */
    public void delete(Instant instant) {
        if (deletedAt == null) {
            deletedAt = instant;
            updatedAt = instant;
        }
    }
}
