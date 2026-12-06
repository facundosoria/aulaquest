package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Practical rubric breakdown, unique per attempt and criterion.
 * Numeric columns preserve exact inputs and weighted contributions.
 */
@Entity
@Table(
        name = "attempt_criterion_score",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_attempt_criterion_score",
                        columnNames = {"attempt_id", "criterion_id"})
        })
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AttemptCriterionScoreEntity {

    /** Maximum length of the Practical criterion identifier. */
    private static final int CRITERION_ID_LENGTH = 100;

    /** Maximum length of the professor-authored criterion label. */
    private static final int LABEL_LENGTH = 255;

    /** Maximum length of the criterion evaluation source. */
    private static final int SOURCE_LENGTH = 20;

    /** Maximum length of the feedback language code. */
    private static final int FEEDBACK_LANGUAGE_LENGTH = 16;

    /** Exact numeric column definition. */
    private static final String NUMERIC_COLUMN = "NUMERIC";

    /** Criterion score identifier. */
    @Id
    private UUID id;

    /** Attempt whose correction reported this criterion. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    /** Identifier of the rubric criterion in Practical. */
    @Column(name = "criterion_id", nullable = false, length = CRITERION_ID_LENGTH)
    private String criterionId;

    /** Professor-authored criterion label, absent when Practical did not report one. */
    @Column(name = "label", length = LABEL_LENGTH)
    private String label;

    /** Criterion weight in percentage points, stored exactly as reported. */
    @Column(name = "weight", nullable = false, columnDefinition = NUMERIC_COLUMN)
    private BigDecimal weight;

    /** Criterion score on the 0 to 100 scale, stored exactly as reported. */
    @Column(name = "score", nullable = false, columnDefinition = NUMERIC_COLUMN)
    private BigDecimal score;

    /** Exact contribution: score times weight divided by 100. */
    @Column(name = "contribution", nullable = false, columnDefinition = NUMERIC_COLUMN)
    private BigDecimal contribution;

    /** Public text that explains the criterion, absent when not published. */
    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    /** How the criterion was evaluated, absent when not published. */
    @Enumerated(EnumType.STRING)
    @Column(name = "source", length = SOURCE_LENGTH)
    private CriterionSource source;

    /** Weight applied after redistribution, absent when not published. */
    @Column(name = "effective_weight", columnDefinition = NUMERIC_COLUMN)
    private BigDecimal effectiveWeight;

    /** Whether Practical excluded the criterion from the grade. */
    @Builder.Default
    @Column(name = "not_applicable", nullable = false)
    private Boolean notApplicable = Boolean.FALSE;

    /** Minimum the criterion had to reach, absent when it had none. */
    @Column(name = "minimum", columnDefinition = NUMERIC_COLUMN)
    private BigDecimal minimum;

    /** Whether the criterion reached its minimum, absent when it had none. */
    @Column(name = "minimum_met")
    private Boolean minimumMet;

    /** Published explanation of the criterion result, absent when there is none. */
    @Column(name = "feedback", columnDefinition = "TEXT")
    private String feedback;

    /** Guidance explaining how the criterion is scored, absent when not published. */
    @Column(name = "scoring_guidance", columnDefinition = "TEXT")
    private String scoringGuidance;

    /** Language of the criterion feedback ({@code es}, {@code en}, {@code pt}). */
    @Column(name = "feedback_language", length = FEEDBACK_LANGUAGE_LENGTH)
    private String feedbackLanguage;

    /** Audit creation timestamp. */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /** Fills the audit column required by the schema before the first insert. */
    @PrePersist
    void fillAuditDefaults() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
