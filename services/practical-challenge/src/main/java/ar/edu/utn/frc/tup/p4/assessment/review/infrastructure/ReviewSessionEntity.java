package ar.edu.utn.frc.tup.p4.assessment.review.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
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
 * A one-time review code issued by a teacher, and the token its exchange handed out.
 *
 * <p>Only the HMAC of the code and the SHA-256 of the token are stored. The code is live while
 * {@code liveAttemptId} holds the attempt; it is cleared when another code replaces it or when the
 * code is exchanged. A review token is valid until {@code tokenExpiresAt} and is bound to the
 * attempt and to the teacher who asked for the code.</p>
 */
@Entity
@Table(name = "assessment_review_sessions",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_review_code_hash", columnNames = "code_hash"),
                @UniqueConstraint(name = "uq_review_live_attempt", columnNames = "live_attempt_id"),
                @UniqueConstraint(name = "uq_review_token_hash", columnNames = "token_hash")},
        indexes = @Index(name = "idx_review_session_attempt_created", columnList = "attempt_id, created_at"))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings({"PMD.CommentSize", "PMD.NullAssignment"})
public class ReviewSessionEntity {

    /** Maximum length of an attempt identifier. */
    private static final int ATTEMPT_LENGTH = 36;

    /** Maximum length of a teacher identifier. */
    private static final int TEACHER_LENGTH = 255;

    /** Length of a hex encoded SHA-256. */
    private static final int HASH_LENGTH = 64;

    /** Generated identifier of the review session. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "review_id", updatable = false)
    private UUID id;

    /** Attempt under review. */
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ATTEMPT_LENGTH)
    private String attemptId;

    /** Teacher who issued the code. */
    @Column(name = "teacher_id", nullable = false, updatable = false, length = TEACHER_LENGTH)
    private String teacherId;

    /** HMAC-SHA-256 of the normalized code, hex encoded. */
    @Column(name = "code_hash", nullable = false, updatable = false, length = HASH_LENGTH)
    private String codeHash;

    /** Moment the code was issued. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Moment the code stops being valid. */
    @Column(name = "code_expires_at", nullable = false, updatable = false)
    private Instant codeExpiresAt;

    /** Moment the code was exchanged, null while unused. */
    @Column(name = "consumed_at")
    private Instant consumedAt;

    /** Moment a newer code replaced this one, null while it was not replaced. */
    @Column(name = "invalidated_at")
    private Instant invalidatedAt;

    /**
     * Equals the attempt id while the code is live and null afterwards. Being unique, it guarantees
     * one live review code per attempt even under concurrent requests.
     */
    @Column(name = "live_attempt_id", length = ATTEMPT_LENGTH)
    private String liveAttemptId;

    /** SHA-256 of the review token, hex encoded; null until the code is exchanged. */
    @Column(name = "token_hash", length = HASH_LENGTH)
    private String tokenHash;

    /** Moment the review token stops working, null until the code is exchanged. */
    @Column(name = "token_expires_at")
    private Instant tokenExpiresAt;

    /**
     * Marks the code as exchanged and stores the token digest.
     * @param at moment of the exchange
     * @param hash SHA-256 of the issued token
     * @param tokenExpiry moment the token stops working
     */
    public void consume(Instant at, String hash, Instant tokenExpiry) {
        this.consumedAt = at;
        this.liveAttemptId = null;
        this.tokenHash = hash;
        this.tokenExpiresAt = tokenExpiry;
    }

    /**
     * Marks the code as replaced by a newer one.
     * @param at moment of the replacement
     */
    public void invalidate(Instant at) {
        this.invalidatedAt = at;
        this.liveAttemptId = null;
    }

    /**
     * Moves the review token expiry forward.
     * @param expiresAt new expiry
     */
    public void extendToken(Instant expiresAt) {
        this.tokenExpiresAt = expiresAt;
    }

    /**
     * Deletes the token digest and expires the token, keeping the row for audit.
     * @param at moment of the revocation
     */
    public void revoke(Instant at) {
        this.tokenHash = null;
        this.tokenExpiresAt = at;
    }
}
