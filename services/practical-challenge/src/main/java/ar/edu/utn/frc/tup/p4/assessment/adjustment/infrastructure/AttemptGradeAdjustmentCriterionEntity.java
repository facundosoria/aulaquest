package ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Schema mapping of {@code attempt_grade_adjustment_criteria} (V210).
 *
 * <p>The application reads and writes the table through {@code AttemptGradeAdjustmentRepository}
 * with JDBC, so this entity has no repository. It exists so that Hibernate creates the table on
 * H2 (dev and in-memory tests, where Flyway is off) and so that {@code ddl-auto=validate}
 * accepts it on PostgreSQL.
 */
@Entity
@Table(name = "attempt_grade_adjustment_criteria")
@IdClass(AttemptGradeAdjustmentCriterionEntity.Key.class)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class AttemptGradeAdjustmentCriterionEntity {

    /** Precision of unconstrained numeric columns so H2 preserves high-precision weights and contributions. */
    private static final int DECIMAL_PRECISION = 38;

    /** Decimal scale on H2 (18 places covers 12-decimal weights and >12-decimal contributions). */
    private static final int DECIMAL_SCALE = 18;

    /** Length of the criterion identifier, as V210 declares it. */
    private static final int CRITERION_ID_LENGTH = 100;

    /** Length of the kind discriminator, as V210 declares it. */
    private static final int KIND_LENGTH = 16;

    /** Length of the evaluation source, as V210 declares it. */
    private static final int SOURCE_LENGTH = 32;

    /** Owning adjustment identifier. */
    @Id
    @Column(name = "adjustment_id", nullable = false, updatable = false)
    private UUID adjustmentId;

    /** Criterion or dimension identifier. */
    @Id
    @Column(name = "criterion_id", nullable = false, updatable = false, length = CRITERION_ID_LENGTH)
    private String criterionId;

    /** Human-readable label, or null. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "label", updatable = false)
    private String label;

    /** Entry discriminator: CRITERION or DIMENSION. */
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false, length = KIND_LENGTH)
    private GradeAdjustmentKind kind;

    /** Configured percentage weight (0 to 100). */
    @Column(name = "weight", nullable = false, updatable = false,
            precision = DECIMAL_PRECISION, scale = DECIMAL_SCALE)
    private BigDecimal weight;

    /** Redistributed percentage weight applied to the grade (0 to 100). */
    @Column(name = "effective_weight", nullable = false, updatable = false,
            precision = DECIMAL_PRECISION, scale = DECIMAL_SCALE)
    private BigDecimal effectiveWeight;

    /** Percentage score (0 to 100). */
    @Column(name = "score", nullable = false, updatable = false,
            precision = DECIMAL_PRECISION, scale = DECIMAL_SCALE)
    private BigDecimal score;

    /** Weighted contribution to the revision grade (>= 0). */
    @Column(name = "contribution", nullable = false, updatable = false,
            precision = DECIMAL_PRECISION, scale = DECIMAL_SCALE)
    private BigDecimal contribution;

    /** Required minimum score for a CRITERION, or null. */
    @Column(name = "minimum", updatable = false,
            precision = DECIMAL_PRECISION, scale = DECIMAL_SCALE)
    private BigDecimal minimum;

    /** Whether a CRITERION met its minimum, or null. */
    @Column(name = "minimum_met", updatable = false)
    private Boolean minimumMet;

    /** Whether the entry is excluded from the grade. */
    @Column(name = "not_applicable", nullable = false, updatable = false)
    private boolean notApplicable;

    /** True only for entries explicitly modified by the professor in this revision. */
    @Column(name = "edited", nullable = false, updatable = false)
    private boolean edited;

    /** Evaluation source (DETERMINISTIC or NON_DETERMINISTIC), or null. */
    @Column(name = "source", updatable = false, length = SOURCE_LENGTH)
    private String source;

    /** Whether a DIMENSION was zeroed by the correctness threshold cap, or null. */
    @Column(name = "capped", updatable = false)
    private Boolean capped;

    /** Composite identifier of {@code attempt_grade_adjustment_criteria}. */
    @EqualsAndHashCode
    public static class Key implements Serializable {

        /** Serialization version. */
        private static final long serialVersionUID = 1L;

        /** Owning adjustment identifier. */
        private UUID adjustmentId;

        /** Criterion or dimension identifier. */
        private String criterionId;
    }
}
