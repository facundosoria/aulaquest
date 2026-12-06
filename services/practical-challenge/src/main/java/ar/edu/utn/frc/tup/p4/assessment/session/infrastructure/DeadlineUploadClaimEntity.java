package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * The single commit a paired desktop sealed at the academic deadline of an attempt. One row per attempt. Only
 * {@code confirmedAt} is ever written after the insert, once and from null, so a retry or a lost answer can never
 * change which commit is delivered.
 */
@Entity
@Table(name = "deadline_upload_claims")
@SuppressWarnings("PMD.CommentSize")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class DeadlineUploadClaimEntity {

    /** Maximum length of an attempt identifier. */
    private static final int ATTEMPT_ID_LENGTH = 36;

    /** Length of a sha-256 object id, the longest accepted. */
    private static final int SHA_LENGTH = 64;

    /** The attempt; at most one claim each. */
    @Id
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ATTEMPT_ID_LENGTH)
    private String attemptId;

    /** The session whose device sealed the commit. */
    @Column(name = "session_id", nullable = false, updatable = false)
    private UUID sessionId;

    /** The sealed commit. */
    @Column(name = "commit_sha", nullable = false, updatable = false, length = SHA_LENGTH)
    private String commitSha;

    /** Opaque identity of the claim, handed back on every replay. */
    @Column(name = "upload_id", nullable = false, updatable = false, unique = true)
    private UUID uploadId;

    /** Instant the claim was made. */
    @Column(name = "claimed_at", nullable = false, updatable = false)
    private Instant claimedAt;

    /** End of the upload window. */
    @Column(name = "upload_until", nullable = false, updatable = false)
    private Instant uploadUntil;

    /** Delivery head read before the claim was stored; null when the branch held only its starter commit. */
    @Column(name = "fallback_sha", updatable = false, length = SHA_LENGTH)
    private String fallbackSha;

    /** Instant the Git relay proved the sealed commit was accepted; null until then. */
    @Column(name = "confirmed_at", updatable = false)
    private Instant confirmedAt;
}
