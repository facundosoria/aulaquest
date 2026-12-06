package ar.edu.utn.frc.tup.p4.assessment.adjustment.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One confirmed change of the grade of an attempt, stored as a numbered revision.
 *
 * <p>The automatic correction is revision 1. Each adjustment is the next revision and keeps the
 * grade it replaced in {@code previousQuality}. The row is immutable. Whether its event reached the
 * Motor is recorded by the platform event outbox, not here.
 *
 * @param adjustmentId the stable identifier of the adjustment, also the audit id
 * @param attemptId the adjusted attempt
 * @param gradeRevision the revision this adjustment creates, two or more
 * @param previousQuality the grade it replaces, or null when the correction had none
 * @param quality the confirmed grade, 0 to 100 with two decimals
 * @param reason why the grade changed
 * @param performedBy the professor who confirmed the grade
 * @param confirmedAt when the professor confirmed it
 * @param correctionId the correction that the adjustment modifies, or null for an inline attempt, which has none
 * @param codeReviewId the published code review the professor cited, or null
 * @param minimumsWaived whether the professor waived the failed required minimums of a global plan attempt, so
 *        the Motor takes the verdict of this revision from the grade alone
 * @param origin who appended the revision: a manual adjustment or a bulk recalculation
 * @param recalculationId the recalculation that appended it, or null when it is manual
 * @param requiredMinimumsMet whether the revision satisfies all required minimums, or null when not applicable
 * @param criteriaRevision true when this revision carries a criterion or dimension breakdown snapshot
 * @param criteria immutable list of criterion or dimension snapshots for this revision (empty for global revisions)
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record GradeAdjustment(UUID adjustmentId, String attemptId, int gradeRevision, BigDecimal previousQuality,
        BigDecimal quality, String reason, String performedBy, Instant confirmedAt, UUID correctionId,
        UUID codeReviewId, GradeAdjustmentOrigin origin, UUID recalculationId, boolean minimumsWaived,
        Boolean requiredMinimumsMet, boolean criteriaRevision, List<GradeAdjustmentCriterion> criteria) {

    /**
     * Enforces defensive copying and immutability of the criteria snapshot list.
     */
    public GradeAdjustment {
        criteria = criteria == null ? List.of() : List.copyOf(criteria);
    }

    /**
     * Compatibility constructor for global grade adjustments without a criterion breakdown.
     *
     * @param id the stable identifier of the adjustment
     * @param attempt the adjusted attempt
     * @param revision the revision this adjustment creates, two or more
     * @param priorQuality the grade it replaces, or null when the correction had none
     * @param confirmedQuality the confirmed grade, 0 to 100 with two decimals
     * @param adjustmentReason why the grade changed
     * @param actor the professor who confirmed the grade
     * @param confirmedInstant when the professor confirmed it
     * @param correction the correction that the adjustment modifies, or null
     * @param review the published code review the professor cited, or null
     * @param adjustmentOrigin who appended the revision
     * @param recalculation the recalculation that appended it, or null
     * @param waived whether failed required minimums were waived
     */
    public GradeAdjustment(UUID id, String attempt, int revision, BigDecimal priorQuality,
            BigDecimal confirmedQuality, String adjustmentReason, String actor, Instant confirmedInstant,
            UUID correction, UUID review, GradeAdjustmentOrigin adjustmentOrigin, UUID recalculation,
            boolean waived) {
        this(id, attempt, revision, priorQuality, confirmedQuality, adjustmentReason, actor, confirmedInstant,
                correction, review, adjustmentOrigin, recalculation, waived, null, false, List.of());
    }
}
