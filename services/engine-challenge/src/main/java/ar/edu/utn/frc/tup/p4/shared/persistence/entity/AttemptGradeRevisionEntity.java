package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Historical grade revision received from a content owner. */
@Entity
@Table(name = "attempt_grade_revision", uniqueConstraints = {
        @UniqueConstraint(name = "uq_attempt_grade_revision_source",
                columnNames = {"attempt_id", "source_revision", "source"}),
        @UniqueConstraint(name = "uq_attempt_grade_revision_audit",
                columnNames = {"attempt_id", "source", "source_audit_id"}),
        @UniqueConstraint(name = "uq_attempt_grade_revision_event", columnNames = "source_event_id")
})
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AttemptGradeRevisionEntity {
    /** Academic score precision. */
    private static final int SCORE_PRECISION = 6;
    /** Academic score scale. */
    private static final int SCORE_SCALE = 2;
    /** Coin amount precision, matching the attempt coins column. */
    private static final int COIN_PRECISION = 12;
    /** Length of source identifier. */
    private static final int SOURCE_LENGTH = 32;
    /** Length of audit and actor identifiers. */
    private static final int AUDIT_LENGTH = 100;
    /** Length of verdict values. */
    private static final int VERDICT_LENGTH = 20;
    /** Length of application status. */
    private static final int STATUS_LENGTH = 24;
    /** Length of the conflict reason. */
    private static final int CONFLICT_REASON_LENGTH = 64;

    /** Receipt identity. */
    @Id
    private UUID id;
    /** Existing attempt being revised. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;
    /** Content owner, for example THEORETICAL or PRACTICAL. */
    @Column(nullable = false, length = SOURCE_LENGTH)
    private String source;
    /** Source academic revision; first published grade is revision one. */
    @Column(name = "source_revision", nullable = false)
    private Integer sourceRevision;
    /** Immutable source audit identity, independent of transport event identity. */
    @Column(name = "source_audit_id", nullable = false, length = AUDIT_LENGTH)
    private String sourceAuditId;
    /** Last known transport identity for this revision. */
    @Column(name = "source_event_id")
    private UUID sourceEventId;
    /** Grade before the content change. */
    @Column(name = "previous_quality", precision = SCORE_PRECISION, scale = SCORE_SCALE)
    private BigDecimal previousQuality;
    /** Full replacement grade from the content owner. */
    @Column(nullable = false, precision = SCORE_PRECISION, scale = SCORE_SCALE)
    private BigDecimal quality;
    /** Prior Motor effective score. */
    @Column(name = "previous_score", precision = SCORE_PRECISION, scale = SCORE_SCALE)
    private BigDecimal previousScore;
    /** Proposed Motor effective score. */
    @Column(name = "proposed_score", precision = SCORE_PRECISION, scale = SCORE_SCALE)
    private BigDecimal proposedScore;
    /** Prior Motor verdict. */
    @Enumerated(EnumType.STRING)
    @Column(name = "previous_verdict", length = VERDICT_LENGTH)
    private AcademicResultStatus previousVerdict;
    /** Proposed Motor verdict. */
    @Enumerated(EnumType.STRING)
    @Column(name = "proposed_verdict", length = VERDICT_LENGTH)
    private AcademicResultStatus proposedVerdict;
    /** Prior awarded coins. */
    @Column(name = "previous_coins", precision = COIN_PRECISION, scale = SCORE_SCALE)
    private BigDecimal previousCoins;
    /** Proposed awarded coins. */
    @Column(name = "proposed_coins", precision = COIN_PRECISION, scale = SCORE_SCALE)
    private BigDecimal proposedCoins;
    /** Prior awarded experience. */
    @Column(name = "previous_experience")
    private Integer previousExperience;
    /** Proposed awarded experience. */
    @Column(name = "proposed_experience")
    private Integer proposedExperience;
    /** Source reason for changing the grade. */
    @Column(columnDefinition = "TEXT")
    private String reason;
    /** Source actor identity, if supplied. */
    @Column(name = "performed_by_user_id", length = AUDIT_LENGTH)
    private String performedByUserId;
    /** Time the content owner confirmed the rectification. */
    @Column(name = "rectified_at")
    private Instant rectifiedAt;
    /** Time Motor received the revision. */
    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;
    /** Processing state; audit values remain fixed when this changes. */
    @Column(name = "application_status", nullable = false, length = STATUS_LENGTH)
    private String applicationStatus;

    /** Time the mutable processing state last changed; absent while only received. */
    @Column(name = "status_updated_at")
    private Instant statusUpdatedAt;

    /** Why the revision is in CONFLICT, e.g. manual-grade; else null. */
    @Column(name = "conflict_reason", length = CONFLICT_REASON_LENGTH)
    private String conflictReason;

    /** Whether the source waived the failed required minimums (V101). */
    @Column(name = "minimums_waived", nullable = false)
    private boolean minimumsWaived;

    /** Whether required minimums are met in this revision (V145). */
    @Column(name = "required_minimums_met")
    private Boolean requiredMinimumsMet;

    /** Whether Motor's calculation diverged from the source's values (V145). */
    @Column(name = "source_mismatch", nullable = false)
    private boolean sourceMismatch;

    /** Original quality sent by the source when Motor's calculation differed (V145). */
    @Column(name = "source_quality", precision = SCORE_PRECISION, scale = SCORE_SCALE)
    private BigDecimal sourceQuality;

    /** Original minimums-met flag sent by the source when it differed (V145). */
    @Column(name = "source_minimums_met")
    private Boolean sourceMinimumsMet;

    /** Criterion or dimension breakdown reported with this revision (V145). */
    @Builder.Default
    @OneToMany(mappedBy = "revision", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @OrderBy("criterionId ASC")
    private List<AttemptGradeRevisionCriterionEntity> criteria = new ArrayList<>();

    /**
     * Attaches a criterion or dimension breakdown row to this revision.
     *
     * @param criterion criterion row to attach
     */
    public void addCriterion(AttemptGradeRevisionCriterionEntity criterion) {
        if (criteria == null) {
            criteria = new ArrayList<>();
        }
        criterion.setRevisionId(id);
        criterion.setRevision(this);
        criteria.add(criterion);
    }

    /** Records the Motor values the revision replaces.
     * @param score effective score
     * @param verdict academic result
     * @param coins awarded coins
     * @param experience awarded experience
     */
    public void recordPrevious(BigDecimal score, AcademicResultStatus verdict, BigDecimal coins, Integer experience) {
        previousScore = score;
        previousVerdict = verdict;
        previousCoins = coins;
        previousExperience = experience;
    }

    /** Records the Motor values the revision produces.
     * @param score effective score
     * @param verdict academic result
     * @param coins awarded coins
     * @param experience awarded experience
     */
    public void recordProposed(BigDecimal score, AcademicResultStatus verdict, BigDecimal coins, Integer experience) {
        proposedScore = score;
        proposedVerdict = verdict;
        proposedCoins = coins;
        proposedExperience = experience;
    }

    /** Changes only the processing state and its timestamp.
     * Source audit values remain immutable.
     * @param status new processing state
     * @param changedAt time of the transition
     */
    public void changeApplicationStatus(String status, Instant changedAt) {
        applicationStatus = Objects.requireNonNull(status, "status");
        statusUpdatedAt = Objects.requireNonNull(changedAt, "changedAt");
    }

    /** Leaves the revision in CONFLICT with its reason.
     * @param conflict CONFLICT state
     * @param classification short classification, at most 64 characters
     * @param changedAt time of the transition
     */
    public void markConflict(String conflict, String classification, Instant changedAt) {
        changeApplicationStatus(conflict, changedAt);
        conflictReason = classification;
    }

    /**
     * Records Motor's calculation when it differs from the source values,
     * preserving the original source values for audit and replay checks.
     *
     * @param calculatedQuality quality calculated by Motor
     * @param calculatedMinimumsMet minimums flag calculated by Motor, or null
     */
    public void applyMotorCalculation(BigDecimal calculatedQuality, Boolean calculatedMinimumsMet) {
        boolean qualityDiffers = calculatedQuality != null && quality.compareTo(calculatedQuality) != 0;
        boolean minimumsDiffer = requiredMinimumsMet != null && calculatedMinimumsMet != null
                && !Objects.equals(requiredMinimumsMet, calculatedMinimumsMet);
        if (!qualityDiffers && !minimumsDiffer) {
            return;
        }
        sourceMismatch = true;
        if (qualityDiffers) {
            sourceQuality = quality;
            quality = calculatedQuality;
        }
        if (minimumsDiffer) {
            sourceMinimumsMet = requiredMinimumsMet;
            requiredMinimumsMet = calculatedMinimumsMet;
        }
    }

    /**
     * Original quality reported by the source before any Motor override.
     *
     * @return source quality when overridden, otherwise {@link #quality}
     */
    public BigDecimal originalSourceQuality() {
        return sourceQuality != null ? sourceQuality : quality;
    }

    /**
     * Original minimums-met flag reported by the source before any override.
     *
     * @return source minimums flag when overridden, else {@link #requiredMinimumsMet}
     */
    public Boolean originalSourceMinimumsMet() {
        return sourceMinimumsMet != null ? sourceMinimumsMet : requiredMinimumsMet;
    }
}
