package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Accounting life-outcome snapshot verified against Motor's own records and stored for reads. */
@Entity
@Table(name = "attempt_life_outcome_reconciliation")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptLifeOutcomeReconciliationEntity {
    /** Maximum length of the settlement status and reason codes. */
    private static final int CODE_LENGTH = 64;

    /** Row identity. */
    @Id
    private UUID id;
    /** Reconciled attempt. */
    @Column(name = "attempt_id", nullable = false, updatable = false)
    private UUID attemptId;
    /** Active Motor closure event the snapshot was verified against. */
    @Column(name = "closure_event_id", nullable = false, updatable = false)
    private UUID closureEventId;
    /** Motor academic result revision (1-based) the snapshot was verified for. */
    @Column(name = "result_revision", nullable = false, updatable = false)
    private Integer resultRevision;
    /** Accounting outcome version of the snapshot. */
    @Column(name = "outcome_version", nullable = false, updatable = false)
    private Integer outcomeVersion;
    /** Accounting event that established the snapshot. */
    @Column(name = "correlation_id", nullable = false, updatable = false)
    private UUID correlationId;
    /** Accounting settlement status of the snapshot. */
    @Column(name = "settlement_status", nullable = false, updatable = false, length = CODE_LENGTH)
    private String settlementStatus;
    /** Whether the snapshot reflects a confirmed reversal. */
    @Column(name = "reversed", nullable = false, updatable = false)
    private Boolean reversed;
    /** Signed net life delta attributable to the attempt. */
    @Column(name = "net_life_delta", nullable = false, updatable = false)
    private Integer netLifeDelta;
    /** Accounting reason of the net outcome, or null. */
    @Column(name = "life_reason", updatable = false, length = CODE_LENGTH)
    private String lifeReason;
    /** Instant Motor verified and stored the snapshot. */
    @Column(name = "reconciled_at", nullable = false, updatable = false)
    private Instant reconciledAt;
}
