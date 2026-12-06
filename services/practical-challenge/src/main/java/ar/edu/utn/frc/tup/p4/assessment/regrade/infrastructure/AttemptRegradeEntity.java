package ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Schema mapping of {@code attempt_regrades} (V60).
 *
 * <p>The application reads and writes the table through {@code AttemptRegradeRepository} with JDBC,
 * so this entity has no repository. It exists so that Hibernate creates the table on H2 (dev and the
 * in-memory tests, where Flyway is off) and so that {@code ddl-auto=validate} accepts it on
 * PostgreSQL. The checks, the foreign key and the indexes live only in V60.
 */
@Entity
@Table(name = "attempt_regrades")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class AttemptRegradeEntity {

    /** Precision of a grade, as V60 declares it. */
    private static final int QUALITY_PRECISION = 5;

    /** Decimal places of a grade, as V60 declares it. */
    private static final int QUALITY_SCALE = 2;

    /** Length of the attempt identifier, as V60 declares it. */
    private static final int ATTEMPT_ID_LENGTH = 36;

    /** Length of a commit identifier, as V60 declares it. */
    private static final int SHA_LENGTH = 40;

    /** Length of the snapshot identifier, as V60 declares it. */
    private static final int SNAPSHOT_SHA_LENGTH = 64;

    /** Length of the snapshot repository, as V60 declares it. */
    private static final int SNAPSHOT_REPO_LENGTH = 255;

    /** Length of the sandbox execution identifier, as V60 declares it. */
    private static final int EXECUTION_ID_LENGTH = 255;

    /** Length of the status, as V60 declares it. */
    private static final int STATUS_LENGTH = 16;

    /** Length of the verdict, as V60 declares it. */
    private static final int VERDICT_LENGTH = 32;

    /** Length of the error reason, as V60 declares it. */
    private static final int ERROR_REASON_LENGTH = 32;

    /** Length of the requesting teacher, as V60 declares it. */
    private static final int REQUESTED_BY_LENGTH = 64;

    /** Stable identifier of the re-correction. */
    @Id
    @Column(name = "regrade_id", nullable = false, updatable = false)
    private UUID regradeId;

    /** The attempt re-corrected. */
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ATTEMPT_ID_LENGTH)
    private String attemptId;

    /** The published review whose suggestions were applied, or null for a retest of the same files (V132). */
    @Column(name = "code_review_id", updatable = false)
    private UUID codeReviewId;

    /** The latest correction at request time, or null. */
    @Column(name = "base_correction_id", updatable = false)
    private UUID baseCorrectionId;

    /** The frozen submission the copy starts from. */
    @Column(name = "submitted_sha", nullable = false, updatable = false, length = SHA_LENGTH)
    private String submittedSha;

    /** The suggestions applied, as comma-separated comment identifiers. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "applied_comment_ids", nullable = false, updatable = false)
    private String appliedCommentIds;

    /** The snapshot repository used by phase 2, or null in local mode. */
    @Column(name = "snapshot_repo", length = SNAPSHOT_REPO_LENGTH)
    private String snapshotRepo;

    /** The snapshot commit used by phase 2, or null in local mode. */
    @Column(name = "snapshot_sha", length = SNAPSHOT_SHA_LENGTH)
    private String snapshotSha;

    /** The sandbox execution of phase 2, or null in local mode. */
    @Column(name = "sandbox_execution_id", length = EXECUTION_ID_LENGTH)
    private String sandboxExecutionId;

    /** The lifecycle state. */
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private String status;

    /** The grade the copy would get, or null. */
    @Column(name = "quality", precision = QUALITY_PRECISION, scale = QUALITY_SCALE)
    private BigDecimal quality;

    /** The verdict of the copy, or null. */
    @Column(name = "verdict", length = VERDICT_LENGTH)
    private String verdict;

    /** The feedback items, as JSON. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "feedback")
    private String feedback;

    /** Why the copy ended in ERROR without a result, or null. */
    @Column(name = "error_reason", length = ERROR_REASON_LENGTH)
    private String errorReason;

    /** The teacher who asked. */
    @Column(name = "requested_by", nullable = false, updatable = false, length = REQUESTED_BY_LENGTH)
    private String requestedBy;

    /** When the re-correction was asked. */
    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    /** When the re-correction finished, or null while pending. */
    @Column(name = "completed_at")
    private Instant completedAt;
}
