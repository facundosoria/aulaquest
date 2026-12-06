package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Result snapshot of one applied grade revision, for consumers.
 * The payload is frozen; the publication fields follow it through
 * the outbox and Accounting's answer (contract, sections 6 and 8).
 */
@Entity
@Table(name = "attempt_result_propagation", uniqueConstraints = {
        @UniqueConstraint(name = "uq_attempt_result_propagation_revision",
                columnNames = {"attempt_id", "result_revision"}),
        @UniqueConstraint(name = "uq_attempt_result_propagation_grade_revision", columnNames = "grade_revision_id")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AttemptResultPropagationEntity {
    /** Written to the outbox under {@link #getEventId()}. */
    public static final String RELEASED = "RELEASED";
    /** Accounting applied the adjustment (LIQUIDATION_ADJUSTED). */
    public static final String ADJUSTED = "ADJUSTED";
    /** Accounting rejected it for good; left for an administrator. */
    public static final String REJECTED = "REJECTED";
    /** ATTEMPT_NOT_SETTLED; published again once the original closure is confirmed. */
    public static final String AWAITING_SETTLEMENT = "AWAITING_SETTLEMENT";
    /** Legacy snapshot without a closure; left for an operator. */
    public static final String HELD = "HELD";
    /** Length of the event type. */
    private static final int TYPE_LENGTH = 64;
    /** Length of the status. */
    private static final int STATUS_LENGTH = 24;

    /** Identity the published event will carry. */
    @Id
    private UUID id;
    /** Rectified attempt. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;
    /** Applied grade revision that produced this result. */
    @Column(name = "grade_revision_id", nullable = false)
    private UUID gradeRevisionId;
    /** Motor result revision; the first result is revision one. */
    @Column(name = "result_revision", nullable = false)
    private Integer resultRevision;
    /** Original closure event, kept by the purge; null if already purged. */
    @Column(name = "closure_event_id")
    private UUID closureEventId;
    /** Proposed event type. */
    @Column(name = "event_type", nullable = false, length = TYPE_LENGTH)
    private String eventType;
    /** Serialized payload frozen when the revision was applied. */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;
    /** Propagation state. */
    @Column(nullable = false, length = STATUS_LENGTH)
    private String status;
    /** Time the revision was applied. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    /** Identity of the current publication; a new one after each rejection. */
    @Column(name = "event_id")
    private UUID eventId;
    /** Time the current publication was written to the outbox. */
    @Column(name = "released_at")
    private Instant releasedAt;
    /** Accounting answer that resolved the current publication. */
    @Column(name = "outcome_event_id")
    private UUID outcomeEventId;
    /** Accounting rejection reason, null when adjusted. */
    @Column(name = "outcome_reason", length = TYPE_LENGTH)
    private String outcomeReason;
    /** Signed coins Accounting moved for this revision. */
    @Column(name = "coins_delta")
    private BigDecimal coinsDelta;
    /** Coins Accounting holds for the attempt after the adjustment. */
    @Column(name = "coins_total")
    private BigDecimal coinsTotal;
    /** Signed lives Accounting moved; null when its answer had none. */
    @Column(name = "life_delta")
    private Integer lifeDelta;
    /** Net life delta of the attempt after this revision. */
    @Column(name = "net_life_delta")
    private Integer netLifeDelta;
    /** Life outcome reason confirmed for this revision. */
    @Column(name = "life_reason", length = TYPE_LENGTH)
    private String lifeReason;
    /** Monotonic Accounting outcome version for this revision. */
    @Column(name = "outcome_version")
    private Integer outcomeVersion;
    /** Time Accounting's answer was recorded. */
    @Column(name = "resolved_at")
    private Instant resolvedAt;
    /** Times it was published again after a TECHNICAL_FAILURE answer. */
    @Column(name = "technical_resends", nullable = false)
    @Builder.Default
    private Integer technicalResends = 0;
}
