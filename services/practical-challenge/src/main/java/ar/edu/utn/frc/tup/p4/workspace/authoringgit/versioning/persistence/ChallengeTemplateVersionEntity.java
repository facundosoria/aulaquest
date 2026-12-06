package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.persistence;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionSource;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionState;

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
import java.util.UUID;

/**
 * Durable write operation of the template ledger. A PENDING row is the shared
 * guard of the challenge; a terminal row is an immutable accepted, partial or
 * failed operation. The sequence is assigned only when a version finalizes.
 */
@Entity
@Table(name = "challenge_template_version")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ChallengeTemplateVersionEntity {

    /** Domain UUID storage width. */
    private static final int ID_LENGTH = 36;

    /** Source and state storage width. */
    private static final int STATE_LENGTH = 16;

    /** Idempotency key storage width. */
    private static final int OPERATION_LENGTH = 128;

    /** Lease token storage width. */
    private static final int TOKEN_LENGTH = 36;

    /** Digest and commit sha storage width. */
    private static final int HASH_LENGTH = 64;

    /** Failure code storage width. */
    private static final int FAILURE_CODE_LENGTH = 64;

    /** Version identifier. */
    @Id
    @Column(name = "version_id", nullable = false, updatable = false)
    private UUID id;

    /** Challenge the operation belongs to. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String challengeId;

    /** Accepted sequence, null until finalization. */
    @Column(name = "sequence_number")
    private Long sequenceNumber;

    /** Origin of the write. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = STATE_LENGTH)
    private TemplateVersionSource source;

    /** Idempotency key of the operation. */
    @Column(name = "operation_id", nullable = false, updatable = false, length = OPERATION_LENGTH)
    private String operationId;

    /** Lifecycle state. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = STATE_LENGTH)
    private TemplateVersionState state;

    /** Accepted version the observed base was compared with. */
    @Column(name = "observed_version_id")
    private UUID observedVersionId;

    /** Fencing token of the write guard while the row is pending. */
    @Column(name = "lease_token", length = TOKEN_LENGTH)
    private String leaseToken;

    /** Instant the current owner must have renewed the guard. */
    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    /** Instant the operation was journaled. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Instant the operation reached its terminal state. */
    @Column(name = "finalized_at")
    private Instant finalizedAt;

    /** Stable failure code of a failed or partial operation. */
    @Column(name = "failure_code", length = FAILURE_CODE_LENGTH)
    private String failureCode;

    /** Digest of the request that produced the version, set when it finalizes. */
    @Column(name = "payload_hash", length = HASH_LENGTH)
    private String payloadHash;

    /** Main commit the save answered with. */
    @Column(name = "result_commit_sha", length = HASH_LENGTH)
    private String resultCommitSha;

    /** Commit instant the save answered with. */
    @Column(name = "result_committed_at")
    private Instant resultCommittedAt;

    /** Whether the version map is sealed against any later row insertion. */
    @Column(nullable = false)
    private boolean sealed;

    /**
     * Marks the row as accepted, partial or failed, sealing its metadata.
     * @param newState terminal state
     * @param sequence the per-challenge sequence, or null for a failed operation
     * @param observed the baseline the operation was planned on
     * @param failure stable failure code, null for a full success
     * @param now instant of finalization
     */
    @SuppressWarnings("PMD.NullAssignment") // Finalization clears the live lease.
    public void finalizeVersion(TemplateVersionState newState, Long sequence, UUID observed, String failure,
            Instant now) {
        this.state = newState;
        this.sequenceNumber = sequence;
        this.observedVersionId = observed;
        this.failureCode = failure;
        this.finalizedAt = now;
        this.leaseToken = null;
        this.leaseExpiresAt = null;
        this.sealed = true;
    }

    /**
     * Records what the save answered with, so a repeated operation id can return it.
     * @param hash digest of the request, may be null
     * @param commitSha main commit of the answer, may be null
     * @param committedAt commit instant of the answer, may be null
     */
    public void recordResult(String hash, String commitSha, Instant committedAt) {
        this.payloadHash = hash;
        this.resultCommitSha = commitSha;
        this.resultCommittedAt = committedAt;
    }

    /**
     * Renews the guard expiry of a live pending row.
     * @param until the new expiry
     */
    public void renewLease(Instant until) {
        this.leaseExpiresAt = until;
    }

    /**
     * Seals a baseline version after its refs were inserted.
     */
    public void seal() {
        this.sealed = true;
    }

    /**
     * Records the observed baseline of the operation.
     * @param observed the accepted version the base was compared with
     */
    public void recordObservedBaseline(UUID observed) {
        this.observedVersionId = observed;
    }
}
