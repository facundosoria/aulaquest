package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Per-criterion or per-dimension score breakdown stored for a practical grade revision.
 */
@SuppressWarnings("PMD.CommentSize")
@Entity
@Table(name = "attempt_grade_revision_criterion")
@IdClass(AttemptGradeRevisionCriterionId.class)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AttemptGradeRevisionCriterionEntity {

    /** Maximum length of the criterion or dimension identifier. */
    private static final int CRITERION_ID_LENGTH = 100;
    /** Maximum length of kind and source values. */
    private static final int ENUM_LENGTH = 32;
    /** Exact numeric column definition matching attempt_criterion_score. */
    private static final String NUMERIC_COLUMN = "NUMERIC";

    /** Owning grade revision identifier. */
    @Id
    @Column(name = "revision_id", nullable = false)
    private UUID revisionId;

    /** Unique criterion or dimension identifier within the revision. */
    @Id
    @Column(name = "criterion_id", nullable = false, length = CRITERION_ID_LENGTH)
    private String criterionId;

    /** Owning grade revision. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "revision_id", insertable = false, updatable = false)
    private AttemptGradeRevisionEntity revision;

    /** Entry kind: CRITERION or DIMENSION. */
    @Column(name = "kind", nullable = false, length = ENUM_LENGTH)
    private String kind;

    /** Optional human-readable label. */
    @Column(name = "label", columnDefinition = "TEXT")
    private String label;

    /** Configured percentage weight. */
    @Column(name = "weight", nullable = false, columnDefinition = NUMERIC_COLUMN)
    private BigDecimal weight;

    /** Weight applied after redistribution, if published. */
    @Column(name = "effective_weight", columnDefinition = NUMERIC_COLUMN)
    private BigDecimal effectiveWeight;

    /** Percentage score from 0 to 100. */
    @Column(name = "score", nullable = false, columnDefinition = NUMERIC_COLUMN)
    private BigDecimal score;

    /** Weighted contribution reported by the source. */
    @Column(name = "contribution", nullable = false, columnDefinition = NUMERIC_COLUMN)
    private BigDecimal contribution;

    /** Optional minimum required score. */
    @Column(name = "minimum", columnDefinition = NUMERIC_COLUMN)
    private BigDecimal minimum;

    /** Whether the criterion reached its minimum, if applicable. */
    @Column(name = "minimum_met")
    private Boolean minimumMet;

    /** Whether the entry was excluded from the grade. */
    @Column(name = "not_applicable", nullable = false)
    private boolean notApplicable;

    /** Whether a dimension was zeroed by the correctness cap (dimensions only). */
    @Column(name = "capped")
    private Boolean capped;

    /** Evaluation source name (for example DETERMINISTIC or NON_DETERMINISTIC). */
    @Column(name = "source", length = ENUM_LENGTH)
    private String source;
}
