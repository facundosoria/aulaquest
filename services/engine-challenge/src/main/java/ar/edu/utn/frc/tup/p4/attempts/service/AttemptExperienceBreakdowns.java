package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.integration.RectifiedCriterion;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import ar.edu.utn.frc.tup.p4.attempts.service.experience.ExperienceRows;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectifiedCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ExperienceBreakdownResponse;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * Capability-local helper that splits base experience rows using either the current applied
 * rectification breakdown or legacy remote dimension breakdowns.
 */
@SuppressWarnings("PMD.CommentSize")
final class AttemptExperienceBreakdowns {

    private AttemptExperienceBreakdowns() {
    }

    /**
     * Splits {@code baseXp} proportionally across all rows of an applied rectification breakdown
     * without re-filtering exclusions or caps.
     *
     * @param baseXp base experience points to split
     * @param rectifiedCriteria applied criterion or dimension rows
     * @return split experience rows, or {@code base} when total contribution is zero
     */
    static List<ExperienceBreakdown.Row> splitRectifiedRows(
            int baseXp, List<AttemptRectifiedCriterionResponse> rectifiedCriteria) {
        if (rectifiedCriteria == null || rectifiedCriteria.isEmpty()) {
            return List.of();
        }
        if (isDimensionBreakdown(rectifiedCriteria)) {
            return ExperienceRows.splitDimensions(Xp.of(baseXp), dimensionSharesOf(rectifiedCriteria));
        }
        List<ExperienceBreakdown.CriterionShare> shares = rectifiedCriteria.stream()
                .map(row -> new ExperienceBreakdown.CriterionShare(
                        row.criterionId(),
                        row.contribution() == null ? BigDecimal.ZERO : row.contribution()))
                .toList();
        return ExperienceRows.split(Xp.of(baseXp), shares);
    }

    /**
     * Splits a single {@code base} experience row into {@code dimension-*} rows when applicable.
     *
     * <p>When the result carries an applied {@code rectification.criteria} snapshot, that snapshot
     * is the exclusive authority: {@code CRITERION} rows prevent falling back to remote dimensions,
     * and {@code DIMENSION} rows use all revision contributions even when original criteria exist or
     * when the revision contributions sum to zero.
     *
     * @param result academic result read from {@link AttemptQueryService}
     * @param dimensions remote Tema 05 dimension breakdown, used only when no rectified criteria exist
     * @return result with split dimension rows when applicable, otherwise {@code result} unchanged
     */
    static AttemptResultResponse withDimensionBreakdown(AttemptResultResponse result, JsonNode dimensions) {
        ExperienceBreakdownResponse breakdown = result.experienceBreakdown();
        if (breakdown == null || breakdown.rows().size() != 1
                || !ExperienceBreakdown.BASE_ROW.equals(breakdown.rows().get(0).rowId())) {
            return result;
        }
        List<AttemptRectifiedCriterionResponse> rectifiedCriteria = result.rectification() == null
                ? List.of() : result.rectification().criteria();
        if (!rectifiedCriteria.isEmpty()) {
            if (!isDimensionBreakdown(rectifiedCriteria)) {
                return result;
            }
            return splitDimensions(result, breakdown, dimensionSharesOf(rectifiedCriteria));
        }
        if (result.criteria() != null && !result.criteria().isEmpty()) {
            return result;
        }
        return splitDimensions(result, breakdown, remoteDimensionShares(dimensions));
    }

    private static boolean isDimensionBreakdown(List<AttemptRectifiedCriterionResponse> rows) {
        return rows.stream().allMatch(row -> RectifiedCriterion.Kind.DIMENSION.name().equals(row.kind()));
    }

    private static List<ExperienceBreakdown.DimensionShare> dimensionSharesOf(
            List<AttemptRectifiedCriterionResponse> rows) {
        return rows.stream()
                .map(row -> new ExperienceBreakdown.DimensionShare(
                        row.criterionId(),
                        row.contribution() == null ? BigDecimal.ZERO : row.contribution()))
                .toList();
    }

    private static AttemptResultResponse splitDimensions(
            AttemptResultResponse result,
            ExperienceBreakdownResponse breakdown,
            List<ExperienceBreakdown.DimensionShare> shares) {
        if (shares.isEmpty()) {
            return result;
        }
        int baseXp = breakdown.rows().get(0).xpAwarded().intValueExact();
        List<ExperienceBreakdown.Row> split = ExperienceRows.splitDimensions(Xp.of(baseXp), shares);
        if (split.isEmpty() || ExperienceBreakdown.BASE_ROW.equals(split.getFirst().rowId())) {
            return result;
        }
        List<ExperienceBreakdownResponse.Row> rows = split.stream()
                .map(row -> new ExperienceBreakdownResponse.Row(row.rowId(), row.xpAwarded()))
                .toList();
        return new AttemptResultResponse(result.attemptId(), result.challengeId(), result.studentId(), result.courseId(),
                result.attemptNumber(), result.category(), result.status(), result.startedAt(), result.submittedAt(),
                result.completedAt(), result.resolutionDurationSeconds(), result.score(), result.verdict(),
                result.coins(), result.experience(), result.maxExperience(), result.approvalThreshold(), result.maxScore(),
                result.thresholdInclusive(), result.requiredMinimumsMet(), result.closureReason(),
                result.correctionDeadline(), result.correctionId(), result.countedScore(), result.nodeId(),
                result.rectification(), result.criteria(), new ExperienceBreakdownResponse(breakdown.totalAwarded(),
                        breakdown.totalCoinsAwarded(), rows, breakdown.modifiers(), breakdown.retryPenalty()),
                result.streaks(),
                result.reservedItems(), result.consumedItemIds(), null, result.timeLimitMinutes(), result.lifeAtStake(),
                result.accountingSettlement(), result.accountingRejection(), result.rewardsSuppressionReason(),
                result.workspacePreparationError(), result.workspacePreparationHttpStatus());
    }

    private static List<ExperienceBreakdown.DimensionShare> remoteDimensionShares(JsonNode dimensions) {
        if (dimensions == null || !dimensions.isArray()) {
            return List.of();
        }
        List<ExperienceBreakdown.DimensionShare> shares = new ArrayList<>();
        for (JsonNode dimension : dimensions) {
            String name = dimension.path("dimension").asText(null);
            BigDecimal weight = number(dimension, "weight");
            BigDecimal contribution = number(dimension, "contribution");
            String outcome = dimension.path("outcome").asText("");
            String status = dimension.path("status").asText("");
            if (name != null && contribution != null && contribution.signum() >= 0
                    && weight != null && weight.signum() > 0
                    && !dimension.path("not_applicable").asBoolean(false)
                    && !"NOT_APPLICABLE".equals(outcome) && !"NOT_APPLICABLE".equals(status)) {
                shares.add(new ExperienceBreakdown.DimensionShare(name, contribution));
            }
        }
        return shares;
    }

    private static BigDecimal number(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isNumber() ? value.decimalValue() : null;
    }
}
