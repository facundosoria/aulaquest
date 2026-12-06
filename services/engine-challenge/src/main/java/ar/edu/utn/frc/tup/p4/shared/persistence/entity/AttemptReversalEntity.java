package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Professor-requested reversal of one already settled Motor attempt. */
@Entity
@Table(name = "attempt_reversal")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public class AttemptReversalEntity {
    /** Longest professor reason accepted by the reason column. */
    public static final int REASON_LENGTH = 512;
    /** Longest Accounting rejection code accepted by the rejection column. */
    public static final int REJECTION_LENGTH = 64;
    /** Length reserved for the requester role column. */
    private static final int ROLE_LENGTH = 32;
    /** Length reserved for the status column. */
    private static final int STATUS_LENGTH = 16;

    /** CHALLENGE_REVERSED event identity, also the correlation id. */
    @Id
    @Column(name = "event_id")
    private UUID eventId;

    /** Original CHALLENGE_COMPLETED event whose payload is repeated. */
    @Column(name = "closure_event_id", nullable = false)
    private UUID closureEventId;

    /** Motor attempt whose settlement is being reversed. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    /** Reason written by the professor requesting the reversal. */
    @Column(name = "reason", nullable = false, length = REASON_LENGTH)
    private String reason;

    /** Professor or administrator that requested the reversal. */
    @Column(name = "requested_by", nullable = false)
    private UUID requestedBy;

    /** Role of the requester, published as requested_by_role. */
    @Column(name = "requested_by_role", nullable = false, length = ROLE_LENGTH)
    private String requestedByRole;

    /** Time the reversal was requested. */
    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    /** Current outcome of the reversal request. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private AttemptReversalStatus status;

    /** Accounting rejection reason code, null while pending or applied. */
    @Column(name = "rejection_reason", length = REJECTION_LENGTH)
    private String rejectionReason;

    /** LIQUIDATION_REVERSED or LIQUIDATION_REVERSAL_REJECTED event identity. */
    @Column(name = "response_event_id")
    private UUID responseEventId;

    /** Time Motor recorded the Accounting outcome. */
    @Column(name = "resolved_at")
    private Instant resolvedAt;

    /** Motor result revision active when the reversal was requested or confirmed. */
    @Column(name = "result_revision")
    private Integer resultRevision;

    /** Incremental life delta moved by the reversal, null when absent. */
    @Column(name = "life_delta")
    private Integer lifeDelta;

    /** Authoritative net life delta of the attempt after the reversal, null when absent. */
    @Column(name = "net_life_delta")
    private Integer netLifeDelta;

    /** Life outcome reason confirmed after the reversal, null when absent. */
    @Column(name = "life_reason", length = REJECTION_LENGTH)
    private String lifeReason;

    /** Monotonic Accounting outcome version after the reversal, null when absent. */
    @Column(name = "outcome_version")
    private Integer outcomeVersion;
}
