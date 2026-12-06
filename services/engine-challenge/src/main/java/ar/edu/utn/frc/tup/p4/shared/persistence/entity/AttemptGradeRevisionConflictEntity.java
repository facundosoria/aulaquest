package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Receipt contradicting a stored grade revision; evidence only. */
@Entity
@Table(name = "attempt_grade_revision_conflict")
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AttemptGradeRevisionConflictEntity {
    /** Academic score precision. */
    private static final int SCORE_PRECISION = 6;
    /** Academic score scale. */
    private static final int SCORE_SCALE = 2;
    /** Length of source identifier. */
    private static final int SOURCE_LENGTH = 32;
    /** Length of audit identifiers. */
    private static final int AUDIT_LENGTH = 100;
    /** Length of the conflict classification. */
    private static final int REASON_LENGTH = 64;

    /** Conflict identity. */
    @Id
    private UUID id;
    /** Attempt the contradictory receipt refers to. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;
    /** Content owner. */
    @Column(nullable = false, length = SOURCE_LENGTH)
    private String source;
    /** Source revision the receipt claims. */
    @Column(name = "source_revision", nullable = false)
    private Integer sourceRevision;
    /** Transport identity of the receipt; null for snapshots. */
    @Column(name = "source_event_id")
    private UUID sourceEventId;
    /** Source audit identity of the receipt. */
    @Column(name = "source_audit_id", length = AUDIT_LENGTH)
    private String sourceAuditId;
    /** Grade the receipt carries. */
    @Column(precision = SCORE_PRECISION, scale = SCORE_SCALE)
    private BigDecimal quality;
    /** Bounded classification, for example event-id-reused. */
    @Column(nullable = false, length = REASON_LENGTH)
    private String reason;
    /** Time Motor detected the contradiction. */
    @Column(name = "detected_at", nullable = false)
    private Instant detectedAt;
}
