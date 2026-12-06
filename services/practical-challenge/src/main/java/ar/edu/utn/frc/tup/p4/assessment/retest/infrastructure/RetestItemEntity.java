package ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Schema mapping of {@code challenge_retest_items} (V132).
 *
 * <p>Same role as {@link RetestBatchEntity}: the table is written with JDBC by {@code RetestRepository};
 * this entity only lets Hibernate create it on H2 and validate it on PostgreSQL. The checks, the foreign
 * key and the indexes live only in V132.
 */
@Entity
@Table(name = "challenge_retest_items")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class RetestItemEntity {

    /** Precision of a grade, as V132 declares it. */
    private static final int QUALITY_PRECISION = 5;

    /** Decimal places of a grade, as V132 declares it. */
    private static final int QUALITY_SCALE = 2;

    /** Length of the attempt identifier, as V132 declares it. */
    private static final int ATTEMPT_ID_LENGTH = 36;

    /** Length of the grading kind, as V132 declares it. */
    private static final int KIND_LENGTH = 8;

    /** Width of a user identifier. */
    private static final int USER_ID_LENGTH = 64;

    /** Length of the status, as V132 declares it. */
    private static final int STATUS_LENGTH = 16;

    /** Length of the reason code, as V132 declares it. */
    private static final int REASON_CODE_LENGTH = 32;

    /** Length of the failure explanation, as V174 declares it. */
    private static final int FAILURE_DETAIL_LENGTH = 500;

    /** Stable identifier of the item. */
    @Id
    @Column(name = "item_id", nullable = false, updatable = false)
    private UUID itemId;

    /** The batch the item belongs to. */
    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    /** Organization that owns the item, the one of its batch. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** The attempt to run again. */
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ATTEMPT_ID_LENGTH)
    private String attemptId;

    /** Who owns the grade of the attempt: the internal engine or a global grading plan. */
    @Column(name = "grading_kind", nullable = false, updatable = false, length = KIND_LENGTH)
    private String gradingKind;

    /** Where the item is in its life. */
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private String status;

    /** Why the item was skipped, failed or left out, or null. */
    @Column(name = "reason_code", length = REASON_CODE_LENGTH)
    private String reasonCode;

    /** The bounded explanation of a failure or a conflict (V174), or null. */
    @Column(name = "failure_detail", length = FAILURE_DETAIL_LENGTH)
    private String failureDetail;

    /** The grade the attempt had when the batch was asked, or null when it was skipped. */
    @Column(name = "previous_quality", updatable = false, precision = QUALITY_PRECISION, scale = QUALITY_SCALE)
    private BigDecimal previousQuality;

    /** The grade revision the attempt had when the batch was asked, or null when it was skipped. */
    @Column(name = "previous_revision", updatable = false)
    private Integer previousRevision;

    /** The re-correction row that runs the attempt, or null before it is dispatched. */
    @Column(name = "regrade_id")
    private UUID regradeId;

    /** The partial correction that gives a first grade to an attempt that had none, or null. */
    @Column(name = "correction_id")
    private UUID correctionId;

    /** The grade adjustment that applied the new grade, or null. */
    @Column(name = "adjustment_id")
    private UUID adjustmentId;

    /** The run that scores the AI criteria of the attempt again (V133), or null. */
    @Column(name = "plan_run_id")
    private UUID planRunId;

    /** Who authorized the spend of the reinference (V133), or null. */
    @Column(name = "ai_authorized_by", length = USER_ID_LENGTH)
    private String aiAuthorizedBy;

    /** When the spend of the reinference was authorized (V133), or null. */
    @Column(name = "ai_authorized_at")
    private Instant aiAuthorizedAt;

    /** How many times the worker failed to authorize the reinference on behalf of the requester (V225). */
    @Column(name = "ai_authorization_attempts", nullable = false, columnDefinition = "integer default 0 not null")
    private int aiAuthorizationAttempts;

    /** When the worker may try to authorize the reinference again (V225), or null. */
    @Column(name = "ai_authorization_next_at")
    private Instant aiAuthorizationNextAt;

    /** When a worker claimed the item, or null. */
    @Column(name = "claimed_at")
    private Instant claimedAt;
}
