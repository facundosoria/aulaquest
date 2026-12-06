package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitAccessMode;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitExpirationMode;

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
 * One-use bootstrap that lets the professor command exchange a short-lived
 * proof for the device credential. Only the SHA-256 of the bootstrap is
 * stored; the row records the owner, challenge, device label and canonical
 * repository URL so the exchange can bind the credential without trusting the
 * client.
 */
@Entity
@Table(name = "teacher_git_bootstrap",
        uniqueConstraints = @UniqueConstraint(name = "uq_teacher_git_bootstrap_hash",
                columnNames = "bootstrap_hash"),
        indexes = @Index(name = "idx_teacher_git_bootstrap_challenge", columnList = "challenge_id"))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitBootstrapEntity {

    /** Length of the owner identifier column. */
    private static final int OWNER_ID_LENGTH = 255;

    /** Length of the challenge identifier column. */
    private static final int CHALLENGE_ID_LENGTH = 36;

    /** Length of the device label column. */
    private static final int DEVICE_LABEL_LENGTH = 255;

    /** Length of the repository URL column. */
    private static final int REPOSITORY_URL_LENGTH = 2048;

    /** Length of a hex encoded SHA-256. */
    private static final int HASH_LENGTH = 64;

    /** Length of the access mode column. */
    private static final int ACCESS_MODE_LENGTH = 16;

    /** Length of the expiration mode column. */
    private static final int EXPIRATION_MODE_LENGTH = 16;

    /** Generated identifier of the bootstrap. */
    @Id
    @Column(name = "bootstrap_id", nullable = false, updatable = false)
    private UUID id;

    /** Professor that requested the bootstrap. */
    @Column(name = "owner_user_id", nullable = false, updatable = false, length = OWNER_ID_LENGTH)
    private String ownerUserId;

    /** Challenge the bootstrap is bound to. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = CHALLENGE_ID_LENGTH)
    private String challengeId;

    /** Label the professor gave the device, carried into the credential. */
    @Column(name = "device_label", nullable = false, updatable = false, length = DEVICE_LABEL_LENGTH)
    private String deviceLabel;

    /** Exact canonical repository URL the bootstrap was issued for. */
    @Column(name = "repository_url", nullable = false, updatable = false, length = REPOSITORY_URL_LENGTH)
    private String repositoryUrl;

    /** SHA-256 of the bootstrap, hex encoded. */
    @Column(name = "bootstrap_hash", nullable = false, updatable = false, length = HASH_LENGTH)
    private String bootstrapHash;

    /** Moment the bootstrap was issued. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Moment the bootstrap stops being valid. */
    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    /** Moment the bootstrap was exchanged, null while unused. */
    @Column(name = "consumed_at")
    private Instant consumedAt;

    /** Moment the bootstrap was cancelled because its group was deleted or revoked. */
    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    /** Optional private group the issued credential will join. */
    @Column(name = "group_id", updatable = false)
    private UUID groupId;

    /** Permission the issued credential will grant. */
    @Enumerated(EnumType.STRING)
    @Builder.Default
    @Column(name = "access_mode", nullable = false, updatable = false, length = ACCESS_MODE_LENGTH)
    private TeacherGitAccessMode accessMode = TeacherGitAccessMode.READ_WRITE;

    /** Expiration shape selected when the bootstrap was issued. */
    @Enumerated(EnumType.STRING)
    @Builder.Default
    @Column(name = "expiration_mode", nullable = false, updatable = false, length = EXPIRATION_MODE_LENGTH)
    private TeacherGitExpirationMode expirationMode = TeacherGitExpirationMode.DURATION;

    /** Credential lifetime in seconds for a selected duration, null for legacy rows. */
    @Column(name = "credential_ttl_seconds", updatable = false)
    private Long credentialTtlSeconds;

    /** Absolute credential deadline resolved from a local calendar date. */
    @Column(name = "credential_expires_at", updatable = false)
    private Instant credentialExpiresAt;
}
