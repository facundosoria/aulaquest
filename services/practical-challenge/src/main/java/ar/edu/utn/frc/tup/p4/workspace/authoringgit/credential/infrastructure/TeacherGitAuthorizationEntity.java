package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitAccessMode;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Long-lived teacher device authorization. Only the SHA-256 of the bearer is
 * stored; the clear token is shown once during the bootstrap exchange. The row
 * is bound to the professor, the challenge, the device label and the exact
 * canonical repository URL it was issued for.
 */
@Entity
@Table(name = "teacher_git_authorization",
        uniqueConstraints = @UniqueConstraint(name = "uq_teacher_git_authorization_token_hash",
                columnNames = "token_hash"),
        indexes = {
                @Index(name = "idx_teacher_git_authorization_owner_challenge",
                        columnList = "owner_user_id, challenge_id"),
                @Index(name = "idx_teacher_git_authorization_challenge", columnList = "challenge_id")})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings({"PMD.CommentSize", "PMD.RedundantFieldInitializer"})
public class TeacherGitAuthorizationEntity {

    /** Length of the owner and challenge identifiers. */
    private static final int ID_LENGTH = 255;

    /** Length of the challenge identifier column. */
    private static final int CHALLENGE_ID_LENGTH = 36;

    /** Length of the device label column. */
    private static final int DEVICE_LABEL_LENGTH = 255;

    /** Length of the repository URL column. */
    private static final int REPOSITORY_URL_LENGTH = 2048;

    /** Length of a hex encoded SHA-256. */
    private static final int HASH_LENGTH = 64;

    /** Length of the stored secret prefix. */
    private static final int TOKEN_PREFIX_LENGTH = 6;

    /** Length of the access mode column. */
    private static final int ACCESS_MODE_LENGTH = 16;

    /** Generated identifier of the authorization. */
    @Id
    @Column(name = "authorization_id", nullable = false, updatable = false)
    private UUID id;

    /** Professor that owns the challenge and the device. */
    @Column(name = "owner_user_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String ownerUserId;

    /** Challenge the credential is bound to. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = CHALLENGE_ID_LENGTH)
    private String challengeId;

    /** Label the professor gave the device, never trusted as hardware identity. */
    @Column(name = "device_label", nullable = false, length = DEVICE_LABEL_LENGTH)
    private String deviceLabel;

    /** Exact canonical repository URL the credential was issued for. */
    @Column(name = "repository_url", nullable = false, length = REPOSITORY_URL_LENGTH)
    private String repositoryUrl;

    /** SHA-256 of the bearer, hex encoded. */
    @Column(name = "token_hash", nullable = false, updatable = false, length = HASH_LENGTH)
    private String tokenHash;

    /** Moment the credential was issued. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Moment the credential was last accepted, null until its first use. */
    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    /** Moment the credential stops being valid, null when it never expires. */
    @Column(name = "expires_at", updatable = false)
    private Instant expiresAt;

    /** Moment the professor revoked the credential, null while active. */
    @Column(name = "revoked_at")
    private Instant revokedAt;

    /** First six characters of the secret bearer, null on legacy rows. */
    @Column(name = "token_prefix", updatable = false, length = TOKEN_PREFIX_LENGTH)
    private String tokenPrefix;

    /** Optional private group of the credential, null when ungrouped. */
    @Column(name = "group_id")
    private UUID groupId;

    /** Permission the credential grants on its repository. */
    @Enumerated(EnumType.STRING)
    @Builder.Default
    @Column(name = "access_mode", nullable = false, length = ACCESS_MODE_LENGTH)
    private TeacherGitAccessMode accessMode = TeacherGitAccessMode.READ_WRITE;

    /** Whether every lifecycle event of this credential is recorded. */
    @Builder.Default
    @Column(name = "history_complete", nullable = false)
    private boolean historyComplete = false;

    /**
     * Revokes the credential. Keeping the first revocation instant makes the
     * operation idempotent.
     * @param instant moment of the revocation
     */
    public void revoke(Instant instant) {
        if (revokedAt == null) {
            revokedAt = instant;
        }
    }

    /**
     * Changes the device label, keeping the expiration and the rest of the row.
     * @param label the new trimmed label
     */
    public void changeDeviceLabel(String label) {
        deviceLabel = label;
    }

    /**
     * Moves the credential to another group, or ungroups it.
     * @param newGroupId the live group id, or {@code null} to ungroup
     */
    public void changeGroup(UUID newGroupId) {
        groupId = newGroupId;
    }

    /**
     * Reduces write access to read-only. Access is never increased in place.
     */
    public void reduceToReadOnly() {
        accessMode = TeacherGitAccessMode.READ_ONLY;
    }
}
