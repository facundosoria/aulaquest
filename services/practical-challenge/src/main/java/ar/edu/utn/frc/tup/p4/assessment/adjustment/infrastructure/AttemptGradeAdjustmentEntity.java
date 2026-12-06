package ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;

import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Schema mapping of {@code attempt_grade_adjustments} (V59).
 *
 * <p>The application reads and writes the table through {@code AttemptGradeAdjustmentRepository}
 * with JDBC, so this entity has no repository. It exists so that Hibernate creates the table on
 * H2 (dev and the in-memory tests, where Flyway is off) and so that {@code ddl-auto=validate}
 * accepts it on PostgreSQL. The checks and the immutability trigger live only in V59 and V86;
 * V105 lets {@code correction_id} be null and V106 adds {@code minimums_waived}.
 */
@Entity
@Table(name = "attempt_grade_adjustments", uniqueConstraints = @UniqueConstraint(
        name = "uq_attempt_grade_adjustments_revision", columnNames = {"attempt_id", "grade_revision"}))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class AttemptGradeAdjustmentEntity {

    /** Precision of a grade, as V59 declares it. */
    private static final int QUALITY_PRECISION = 5;

    /** Decimal places of a grade, as V59 declares it. */
    private static final int QUALITY_SCALE = 2;

    /** Length of the attempt identifier, as V59 declares it. */
    private static final int ATTEMPT_ID_LENGTH = 36;

    /** Length of the professor identifier, as V59 declares it. */
    private static final int PERFORMED_BY_LENGTH = 64;

    /** Length of the origin, as V128 declares it. */
    private static final int ORIGIN_LENGTH = 16;

    /** Stable identifier of the adjustment. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** The adjusted attempt. */
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ATTEMPT_ID_LENGTH)
    private String attemptId;

    /** The revision this adjustment creates. */
    @Column(name = "grade_revision", nullable = false, updatable = false)
    private int gradeRevision;

    /** The grade the adjustment replaces, or null. */
    @Column(name = "previous_quality", precision = QUALITY_PRECISION, scale = QUALITY_SCALE, updatable = false)
    private BigDecimal previousQuality;

    /** The confirmed grade. */
    @Column(name = "quality", nullable = false, precision = QUALITY_PRECISION, scale = QUALITY_SCALE,
            updatable = false)
    private BigDecimal quality;

    /** Why the grade changed. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "reason", nullable = false, updatable = false)
    private String reason;

    /** The professor who confirmed the grade. */
    @Column(name = "performed_by", nullable = false, updatable = false, length = PERFORMED_BY_LENGTH)
    private String performedBy;

    /** When the grade was confirmed. */
    @Column(name = "confirmed_at", nullable = false, updatable = false)
    private Instant confirmedAt;

    /** The correction the adjustment modifies, or null for an inline attempt, which has no correction row (V105). */
    @Column(name = "correction_id", updatable = false)
    private UUID correctionId;

    /** The cited published code review, or null. */
    @Column(name = "code_review_id", updatable = false)
    private UUID codeReviewId;

    /** Whether the professor waived the failed required minimums of the attempt (V106). */
    @Column(name = "minimums_waived", nullable = false, updatable = false)
    private boolean minimumsWaived;

    /** Who appended the revision: a manual adjustment or a bulk recalculation (V128). */
    @Enumerated(EnumType.STRING)
    @Column(name = "origin", nullable = false, updatable = false, length = ORIGIN_LENGTH)
    private GradeAdjustmentOrigin origin;

    /** The recalculation that appended the revision, or null when it is manual (V128). */
    @Column(name = "recalculation_id", updatable = false)
    private UUID recalculationId;

    /** Whether the revision satisfies all required minimums, or null when not applicable (V210). */
    @Column(name = "required_minimums_met", updatable = false)
    private Boolean requiredMinimumsMet;

    /** Whether this revision carries a criterion or dimension breakdown snapshot (V210). */
    @Column(name = "criteria_revision", nullable = false, updatable = false)
    private boolean criteriaRevision;
}
