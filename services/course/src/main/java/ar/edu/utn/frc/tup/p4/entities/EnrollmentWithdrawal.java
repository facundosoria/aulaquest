package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Audit record of an Enrollment withdrawal: who withdrew it, when and why.
 * The Enrollment itself is kept as an inactive row.
 */
@Entity
@Table(name = "enrollment_withdrawal")
@Getter
@NoArgsConstructor
public class EnrollmentWithdrawal {

    /** Maximum allowed characters for the reason column. */
    public static final int MAX_REASON_LENGTH = 500;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Enrollment that was withdrawn. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "enrollment_id", nullable = false, updatable = false)
    private Enrollment enrollment;

    /** Mandatory justification written by the acting user. */
    @Column(name = "reason", nullable = false, length = MAX_REASON_LENGTH, updatable = false)
    private String reason;

    /** User who performed the withdrawal. */
    @Column(name = "performed_by_user", nullable = false, updatable = false)
    private UUID performedByUser;

    /** Moment the withdrawal took place. */
    @Column(name = "withdrawal_datetime", nullable = false, updatable = false)
    private LocalDateTime withdrawalDatetime;

    /** Creation timestamp. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** User who created the row. */
    @Column(name = "created_user")
    private UUID createdUser;

    /** Last update timestamp. */
    @Column(name = "last_updated_datetime", nullable = false)
    private LocalDateTime lastUpdatedDatetime;

    /** User who last changed the row. */
    @Column(name = "last_updated_user")
    private UUID lastUpdatedUser;

    /**
     * Records the withdrawal of an Enrollment.
     *
     * @param withdrawnEnrollment Enrollment that was withdrawn
     * @param withdrawalReason mandatory justification
     * @param actor user who performed the withdrawal
     */
    public EnrollmentWithdrawal(Enrollment withdrawnEnrollment, String withdrawalReason, UUID actor) {
        this.enrollment = withdrawnEnrollment;
        this.reason = withdrawalReason;
        this.performedByUser = actor;
        this.withdrawalDatetime = LocalDateTime.now();
        this.createdDatetime = this.withdrawalDatetime;
        this.createdUser = actor;
        this.lastUpdatedDatetime = this.withdrawalDatetime;
        this.lastUpdatedUser = actor;
    }

    /** Fills the timestamps for a row built without the constructor. */
    @PrePersist
    void prePersist() {
        if (withdrawalDatetime == null) {
            withdrawalDatetime = LocalDateTime.now();
        }
        if (createdDatetime == null) {
            createdDatetime = withdrawalDatetime;
        }
        if (lastUpdatedDatetime == null) {
            lastUpdatedDatetime = createdDatetime;
        }
    }
}
