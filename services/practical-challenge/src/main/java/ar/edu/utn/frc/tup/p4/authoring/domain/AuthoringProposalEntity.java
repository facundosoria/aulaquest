package ar.edu.utn.frc.tup.p4.authoring.domain;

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

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * Validated change set delivered for professor review. It is a document, never
 * an applied change: accepting it only returns the selected contents to the
 * front, and Git is written exclusively by the existing template save.
 */
@Entity
@Table(name = "authoring_proposals")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AuthoringProposalEntity {

    /** Length of a UUID column. */
    private static final int UUID_LENGTH = 36;

    /** Length of an identifier column. */
    private static final int IDENTIFIER_LENGTH = 64;

    /** Length of a SHA-256 hex column. */
    private static final int HASH_LENGTH = 64;

    /** Length of a status column. */
    private static final int STATUS_LENGTH = 20;

    /** Proposal identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false, length = UUID_LENGTH)
    private String id;

    /** Operation that produced the proposal; one proposal per operation. */
    @Column(name = "operation_id", nullable = false, updatable = false, length = UUID_LENGTH)
    private String operationId;

    /** Challenge the proposal belongs to. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = UUID_LENGTH)
    private String challengeId;

    /** Professor that may review the proposal. */
    @Column(name = "teacher_id", nullable = false, updatable = false, length = IDENTIFIER_LENGTH)
    private String teacherId;

    /** Challenge version the change set was generated from. */
    @Column(name = "base_revision", nullable = false, updatable = false, length = HASH_LENGTH)
    private String baseRevision;

    /** Canonical hash of the snapshot the change set was validated against. */
    @Column(name = "snapshot_sha256", nullable = false, updatable = false, length = HASH_LENGTH)
    private String snapshotSha256;

    /** Validated change set schema v1, as a JSON document. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "change_set", nullable = false, updatable = false)
    private String changeSet;

    /** Hash of the validated change set bytes. */
    @Column(name = "content_sha256", nullable = false, updatable = false, length = HASH_LENGTH)
    private String contentSha256;

    /** Review state. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private AuthoringProposalStatus status;

    /** Creation instant. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Last transition instant. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Instant the review window expires. */
    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    /** Instant the professor decided, or null while pending. */
    @Column(name = "decided_at")
    private Instant decidedAt;

    /**
     * Accepts the proposal. It never writes Git or the challenge template.
     * @param now the decision instant
     */
    public void accept(Instant now) {
        this.status = AuthoringProposalStatus.ACCEPTED;
        this.decidedAt = now;
        this.updatedAt = now;
    }

    /**
     * Rejects the proposal.
     * @param now the decision instant
     */
    public void reject(Instant now) {
        this.status = AuthoringProposalStatus.REJECTED;
        this.decidedAt = now;
        this.updatedAt = now;
    }

    /**
     * Marks the proposal stale because the challenge version moved.
     * @param now the transition instant
     */
    public void markStale(Instant now) {
        this.status = AuthoringProposalStatus.STALE;
        this.updatedAt = now;
    }

    /**
     * Marks the proposal expired.
     * @param now the transition instant
     */
    public void markExpired(Instant now) {
        this.status = AuthoringProposalStatus.EXPIRED;
        this.updatedAt = now;
    }
}
