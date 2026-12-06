package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.enums.ChallengeCopyStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Durable record of one practical challenge copy, keyed by the destination
 * challenge. It is the idempotency key of the operation and keeps the
 * provenance of the content, so a replay answers the original result without
 * touching Git again.
 */
@Entity
@Table(name = "practical_challenge_copies")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings({"PMD.CommentSize", "PMD.NullAssignment"})
public class PracticalChallengeCopyEntity {

    /** Width of a challenge identifier. */
    private static final int CHALLENGE_ID_LENGTH = 36;

    /** Width of a Git commit sha. */
    private static final int COMMIT_LENGTH = 64;

    /** Width of a SHA-256 request fingerprint. */
    private static final int HASH_LENGTH = 64;

    /** Width of a repository URL. */
    private static final int URL_LENGTH = 255;

    /** Width of the status column. */
    private static final int STATUS_LENGTH = 32;

    /** Width of a stable failure code. */
    private static final int FAILURE_CODE_LENGTH = 64;

    /** Destination challenge, the idempotency key of the copy. */
    @Id
    @Column(name = "destination_challenge_id", nullable = false, updatable = false, length = CHALLENGE_ID_LENGTH)
    private String destinationChallengeId;

    /** Organization of the service that requested the copy. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Source challenge the content comes from. */
    @Column(name = "source_challenge_id", nullable = false, length = CHALLENGE_ID_LENGTH)
    private String sourceChallengeId;

    /** Source revision Motor reviewed: an academic version or a commit sha. */
    @Column(name = "source_revision", nullable = false, length = COMMIT_LENGTH)
    private String sourceRevision;

    /** Source template repository. */
    @Column(name = "source_repository", nullable = false, length = URL_LENGTH)
    private String sourceRepository;

    /** Source template commit recorded as provenance of the copy. */
    @Column(name = "source_commit", nullable = false, length = COMMIT_LENGTH)
    private String sourceCommit;

    /** Professor the copy is attributed to. */
    @Column(name = "target_professor_id", nullable = false, length = URL_LENGTH)
    private String targetProfessorId;

    /** New repository created for the destination, absent until it exists. */
    @Column(name = "repository_url", length = URL_LENGTH)
    private String repositoryUrl;

    /** Fingerprint of the whole request, to tell a replay from a different body. */
    @Column(name = "request_hash", nullable = false, length = HASH_LENGTH)
    private String requestHash;

    /** Current state of the copy. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private ChallengeCopyStatus status;

    /** Stable code of the failure that stopped the copy, or null. */
    @Column(name = "failure_code", length = FAILURE_CODE_LENGTH)
    private String failureCode;

    /** Token of the attempt that owns the row; a takeover replaces it, so a stale attempt cannot finish. */
    @Column(name = "claim_token", length = CHALLENGE_ID_LENGTH)
    private String claimToken;

    /** Creation instant. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Instant of the last state change. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Starts or restarts a copy. A FAILED operation is reused, so its source
     * and request fingerprint move to the new request while a concurrent
     * COMPLETED or IN_PROGRESS operation is left untouched.
     * @param newSourceChallengeId the source challenge
     * @param newSourceRevision the immutable source revision
     * @param newSourceRepository the source repository
     * @param newSourceCommit the immutable source commit
     * @param newTargetProfessorId the professor the copy is attributed to
     * @param newRequestHash the fingerprint of the request
     * @param now the instant the operation starts
     * @return the same entity, ready to persist
     */
    public PracticalChallengeCopyEntity restart(String newSourceChallengeId, String newSourceRevision,
            String newSourceRepository, String newSourceCommit, String newTargetProfessorId, String newRequestHash,
            Instant now) {
        this.sourceChallengeId = newSourceChallengeId;
        this.sourceRevision = newSourceRevision;
        this.sourceRepository = newSourceRepository;
        this.sourceCommit = newSourceCommit;
        this.targetProfessorId = newTargetProfessorId;
        this.requestHash = newRequestHash;
        this.status = ChallengeCopyStatus.IN_PROGRESS;
        this.claimToken = UUID.randomUUID().toString();
        this.repositoryUrl = null;
        this.failureCode = null;
        this.createdAt = now;
        this.updatedAt = now;
        return this;
    }

    /**
     * Whether the attempt holding this token still owns the operation.
     * @param token the token the attempt received when it started
     * @return {@code true} when it is the current owner
     */
    public boolean isClaimedBy(String token) {
        return Objects.equals(this.claimToken, token);
    }

    /**
     * Records the repository and the immutable commit the copy produced.
     * @param newRepositoryUrl the new repository
     * @param newSourceCommit the source commit the content was copied at
     * @param now the instant the copy completes
     */
    public void complete(String newRepositoryUrl, String newSourceCommit, Instant now) {
        this.repositoryUrl = newRepositoryUrl;
        this.sourceCommit = newSourceCommit;
        this.status = ChallengeCopyStatus.COMPLETED;
        this.failureCode = null;
        this.updatedAt = now;
    }

    /**
     * Records that the operation failed after a repository may have been
     * created: the repository is never reused and a replay is refused until
     * the durable marker is cleaned up.
     * @param newRepositoryUrl the created repository, or null when none was created
     * @param newFailureCode the stable failure code
     * @param now the instant of the transition
     */
    public void markCleanupPending(String newRepositoryUrl, String newFailureCode, Instant now) {
        this.repositoryUrl = newRepositoryUrl;
        this.status = ChallengeCopyStatus.CLEANUP_PENDING;
        this.failureCode = newFailureCode;
        this.updatedAt = now;
    }

    /**
     * Records that the operation failed before any repository was published,
     * so the same request may be retried.
     * @param newFailureCode the stable failure code
     * @param now the instant of the transition
     */
    public void fail(String newFailureCode, Instant now) {
        this.status = ChallengeCopyStatus.FAILED;
        this.failureCode = newFailureCode;
        this.updatedAt = now;
    }
}
