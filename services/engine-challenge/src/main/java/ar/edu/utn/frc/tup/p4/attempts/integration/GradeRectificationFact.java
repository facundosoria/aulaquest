package ar.edu.utn.frc.tup.p4.attempts.integration;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Source-owned grade rectification of an attempt that already has its first grade.
 *
 * @param attemptId Motor attempt identity
 * @param gradeRevision source academic revision, two or higher
 * @param previousQuality source grade replaced by this revision
 * @param quality replacement source grade
 * @param auditId immutable source audit identity
 * @param reason source reason for the change
 * @param performedByUserId source actor, kept as text
 * @param rectifiedAt time the source confirmed the change
 * @param minimumsWaived whether the source waived the failed required minimums of the attempt for this revision
 * @param criteria full practical criterion or dimension breakdown for this revision, or null when absent
 * @param requiredMinimumsMet whether all required minimums are met in this revision, or null when absent
 * @param criteriaValidationError shape validation error on new practical fields, or null when valid
 */
@SuppressWarnings("PMD.CommentSize")
public record GradeRectificationFact(
        UUID attemptId,
        int gradeRevision,
        BigDecimal previousQuality,
        BigDecimal quality,
        String auditId,
        String reason,
        String performedByUserId,
        Instant rectifiedAt,
        boolean minimumsWaived,
        List<RectifiedCriterion> criteria,
        Boolean requiredMinimumsMet,
        String criteriaValidationError) {

    /** Creates an immutable defensive copy of {@code criteria} when non-null. */
    public GradeRectificationFact {
        if (criteria != null) {
            criteria = List.copyOf(criteria);
        }
    }
}
