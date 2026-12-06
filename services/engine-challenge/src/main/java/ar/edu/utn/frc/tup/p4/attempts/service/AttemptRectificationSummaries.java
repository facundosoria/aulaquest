package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.integration.RectifiedCriterion;
import ar.edu.utn.frc.tup.p4.attempts.model.GradeRevisionCalculation;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectificationSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectifiedCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionCriterionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds {@link AttemptRectificationSummaryResponse} views from persisted grade revisions
 * without mutating source rows.
 */
@SuppressWarnings("PMD.CommentSize")
public final class AttemptRectificationSummaries {

    /** Logger for corrupt revision states. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptRectificationSummaries.class);
    /** Revision number of the original unrectified result. */
    private static final int ORIGINAL_REVISION = 1;

    private AttemptRectificationSummaries() {
    }

    /**
     * Summarizes all received revisions of one attempt into the API rectification summary.
     *
     * @param revisions all received revisions of the attempt (in any order)
     * @return rectification summary, or {@code null} when no revision has been received
     */
    public static AttemptRectificationSummaryResponse summarize(List<AttemptGradeRevisionEntity> revisions) {
        if (revisions == null || revisions.isEmpty()) {
            return null;
        }
        List<AttemptGradeRevisionEntity> ordered = revisions.stream()
                .sorted(Comparator.comparingInt(AttemptGradeRevisionEntity::getSourceRevision))
                .toList();
        AttemptGradeRevisionEntity latestReceived = ordered.getLast();
        String status = resolvedStatus(latestReceived);
        List<AttemptGradeRevisionEntity> applied = ordered.stream()
                .filter(row -> AttemptGradeRectification.APPLIED.equals(row.getApplicationStatus()))
                .toList();
        if (applied.isEmpty()) {
            return new AttemptRectificationSummaryResponse(
                    ORIGINAL_REVISION,
                    latestReceived.getSource(),
                    ORIGINAL_REVISION,
                    null,
                    null,
                    List.of(),
                    status,
                    null);
        }
        AttemptGradeRevisionEntity current = applied.getLast();
        return new AttemptRectificationSummaryResponse(
                applied.size() + 1,
                current.getSource(),
                current.getSourceRevision(),
                current.getQuality(),
                current.getRectifiedAt(),
                mapCriteria(current.getCriteria()),
                status,
                resolveRequiredMinimumsMet(applied));
    }

    private static Boolean resolveRequiredMinimumsMet(List<AttemptGradeRevisionEntity> applied) {
        Boolean override = null;
        for (AttemptGradeRevisionEntity revision : applied) {
            List<AttemptGradeRevisionCriterionEntity> rows = revision.getCriteria();
            if (rows != null && !rows.isEmpty()) {
                Boolean calculated = GradeRevisionCalculation.calculate(rows).requiredMinimumsMet();
                if (calculated != null) {
                    override = calculated;
                }
            }
        }
        return override;
    }

    private static String resolvedStatus(AttemptGradeRevisionEntity latestReceived) {
        String raw = latestReceived.getApplicationStatus();
        if (AttemptGradeRectification.SUPERSEDED.equals(raw)) {
            LOGGER.warn("GRADE_REVISION_SUPERSEDED_AS_LATEST attemptId={} revisionId={} sourceRevision={}",
                    latestReceived.getAttemptId(), latestReceived.getId(), latestReceived.getSourceRevision());
            return AttemptGradeRectification.APPLIED;
        }
        return raw;
    }

    private static List<AttemptRectifiedCriterionResponse> mapCriteria(
            List<AttemptGradeRevisionCriterionEntity> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        return rows.stream()
                .sorted(Comparator.comparing(
                        AttemptGradeRevisionCriterionEntity::getCriterionId,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .map(AttemptRectificationSummaries::toCriterionResponse)
                .toList();
    }

    private static AttemptRectifiedCriterionResponse toCriterionResponse(AttemptGradeRevisionCriterionEntity row) {
        boolean isDimension = RectifiedCriterion.Kind.DIMENSION.name().equals(row.getKind());
        return new AttemptRectifiedCriterionResponse(
                row.getCriterionId(),
                row.getLabel(),
                null,
                parseSource(row.getSource()),
                row.getWeight(),
                appliedWeight(row),
                row.isNotApplicable(),
                isDimension ? null : row.getMinimum(),
                isDimension ? null : GradeRevisionCalculation.effectiveMinimumMet(row),
                row.getScore(),
                GradeRevisionCalculation.effectiveContribution(row),
                null,
                null,
                null,
                row.getKind(),
                isDimension ? row.getCapped() : null);
    }

    private static BigDecimal appliedWeight(AttemptGradeRevisionCriterionEntity row) {
        return row.getEffectiveWeight() != null ? row.getEffectiveWeight() : row.getWeight();
    }

    private static CriterionSource parseSource(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return CriterionSource.valueOf(raw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
