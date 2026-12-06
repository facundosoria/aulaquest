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
 * Exit pass of one student in one exit QR class. The logged-in student shows
 * it when leaving; a professor or an enabled phone scans it and only then sets
 * the student present.
 */
@Entity
@Table(name = "attendance_exit_pass",
        uniqueConstraints = {
                @UniqueConstraint(columnNames = {"class_session_id", "student_id"}),
                @UniqueConstraint(columnNames = {"token"})})
@Getter
@Setter
@NoArgsConstructor
public class AttendanceExitPass extends AttendanceAudited {

    /** Length of the column that holds the token. */
    public static final int TOKEN_LENGTH = 64;

    /** Class the pass belongs to. */
    @Column(name = "class_session_id", nullable = false)
    private UUID classSessionId;

    /** User identifier of the student who owns the pass. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** Random value carried by the QR on the phone of the student. */
    @Column(name = "token", nullable = false, length = TOKEN_LENGTH)
    private String token;

    /** When the pass was scanned; null while the student has not left. */
    @Column(name = "redeemed_at")
    private LocalDateTime redeemedAt;

    /** Professor accountable for the scan: the one who enabled the phone. */
    @Column(name = "redeemed_by")
    private UUID redeemedBy;

    /** Phone that scanned the pass. */
    @Column(name = "redeemed_scanner_id")
    private UUID redeemedScannerId;

    /**
     * Whether the pass was already scanned.
     *
     * @return true once redeemed
     */
    public boolean isRedeemed() {
        return redeemedAt != null;
    }

    /**
     * Records the scan of the pass. A pass is redeemed only once.
     *
     * @param scanner phone that scanned it
     * @param when moment of the scan
     */
    public void redeem(AttendanceExitScanner scanner, LocalDateTime when) {
        if (isRedeemed()) {
            return;
        }
        redeemedAt = when;
        redeemedBy = scanner.getCreatedUser();
        redeemedScannerId = scanner.getId();
        markUpdatedBy(scanner.getCreatedUser());
    }
}
