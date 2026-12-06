package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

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
 * A pairing code issued for an attempt. Only the HMAC of the code is stored
 * (CON-302); the attempt is a plain column, with no relation to its entity.
 */
@Entity
@Table(name = "assessment_pairing_codes",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_pairing_code_hash", columnNames = "code_hash"),
                @UniqueConstraint(name = "uq_pairing_code_live_attempt", columnNames = "live_attempt_id")},
        indexes = @Index(name = "idx_pairing_code_attempt_created", columnList = "attempt_id, created_at"))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class PairingCodeEntity {

    /** Maximum length of an attempt identifier. */
    private static final int ID_LENGTH = 36;

    /** Length of a hex encoded SHA-256. */
    private static final int HASH_LENGTH = 64;

    /** Generated identifier of the code. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "code_id", updatable = false)
    private UUID id;

    /** Attempt the code opens. */
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String attemptId;

    /** Student the code was issued to. */
    @Column(name = "student_id", nullable = false, updatable = false)
    private String studentId;

    /** HMAC-SHA-256 of the normalized code, hex encoded. */
    @Column(name = "code_hash", nullable = false, updatable = false, length = HASH_LENGTH)
    private String codeHash;

    /** Moment the code was issued. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Moment the code stops being valid. */
    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    /** Moment the code was exchanged, null while unused. */
    @Column(name = "consumed_at")
    private Instant consumedAt;

    /** Moment a newer code replaced this one, null while not replaced. */
    @Column(name = "invalidated_at")
    private Instant invalidatedAt;

    /**
     * Equals the attempt id while the code is live (not consumed, not replaced) and
     * null afterwards. Being unique, it guarantees one live code per attempt even
     * under concurrent requests.
     */
    @Column(name = "live_attempt_id", length = ID_LENGTH)
    private String liveAttemptId;
}
