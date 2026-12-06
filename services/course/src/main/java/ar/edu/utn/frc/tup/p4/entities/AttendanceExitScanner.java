package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A phone a professor enabled to scan the exit passes of one class. The
 * professor shows a single-use pairing code on their own screen; the phone
 * that scans it receives a credential. Only hashes are stored.
 */
@Entity
@Table(name = "attendance_exit_scanner",
        uniqueConstraints = {
                @UniqueConstraint(columnNames = {"class_session_id", "number"}),
                @UniqueConstraint(columnNames = {"pairing_code_hash"}),
                @UniqueConstraint(columnNames = {"credential_hash"})})
@Getter
@Setter
@NoArgsConstructor
public class AttendanceExitScanner extends AttendanceAudited {

    /** Length of the columns that hold a SHA-256 hash in hexadecimal. */
    public static final int HASH_LENGTH = 64;

    /** Class the phone scans passes for. */
    @Column(name = "class_session_id", nullable = false)
    private UUID classSessionId;

    /** Order of the phone in the class, shown as "Phone 1", "Phone 2"... */
    @Column(name = "number", nullable = false)
    private int number;

    /** Hash of the single-use code the professor shows on screen. */
    @Column(name = "pairing_code_hash", nullable = false, length = HASH_LENGTH)
    private String pairingCodeHash;

    /** Moment the pairing code stops working. */
    @Column(name = "pairing_expires_at", nullable = false)
    private LocalDateTime pairingExpiresAt;

    /** Hash of the credential the phone keeps; null until a phone pairs. */
    @Column(name = "credential_hash", length = HASH_LENGTH)
    private String credentialHash;

    /** When a phone used the pairing code. */
    @Column(name = "paired_at")
    private LocalDateTime pairedAt;

    /** Last time the phone scanned a pass. */
    @Column(name = "last_used_at")
    private LocalDateTime lastUsedAt;

    /** When the professor removed the phone; null while it is enabled. */
    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    /** Professor who removed the phone. */
    @Column(name = "revoked_by")
    private UUID revokedBy;

    /**
     * Whether a phone already used the pairing code.
     *
     * @return true once paired
     */
    public boolean isPaired() {
        return pairedAt != null;
    }

    /**
     * Whether the professor removed the phone.
     *
     * @return true once revoked
     */
    public boolean isRevoked() {
        return revokedAt != null;
    }

    /**
     * Whether the pairing code can still be used at a given moment.
     *
     * @param now current moment
     * @return true when nobody used it, it is not revoked and it has not expired
     */
    public boolean canPair(LocalDateTime now) {
        return !isPaired() && !isRevoked() && now.isBefore(pairingExpiresAt);
    }

    /**
     * State of the phone at a given moment, for the list the professor sees.
     *
     * @param now current moment
     * @return removed, enabled, waiting for its code to be scanned, or expired unused
     */
    public AttendanceExitScannerStatus statusAt(LocalDateTime now) {
        if (isRevoked()) {
            return AttendanceExitScannerStatus.REVOKED;
        }
        if (isPaired()) {
            return AttendanceExitScannerStatus.ENABLED;
        }
        return now.isBefore(pairingExpiresAt) ? AttendanceExitScannerStatus.PENDING
                : AttendanceExitScannerStatus.EXPIRED;
    }

    /**
     * Removes the phone: its credential and its pending code stop working.
     *
     * @param professorId professor who removed it
     * @param now moment of the removal
     */
    public void revoke(UUID professorId, LocalDateTime now) {
        if (isRevoked()) {
            return;
        }
        revokedAt = now;
        revokedBy = professorId;
        markUpdatedBy(professorId);
    }
}
