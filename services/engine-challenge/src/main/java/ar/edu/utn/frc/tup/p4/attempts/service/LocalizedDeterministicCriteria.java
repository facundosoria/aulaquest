package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectificationSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectifiedCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionDetailResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * Overlays localized texts from Practical onto DETERMINISTIC criteria;
 * NON_DETERMINISTIC criteria retain their stored LLM text and language.
 */
final class LocalizedDeterministicCriteria {

    private LocalizedDeterministicCriteria() {
        // Static overlay helper only.
    }

    /**
     * Whether the result contains any deterministic criterion in either the original
     * breakdown or the current applied rectification breakdown.
     *
     * @param result academic result
     * @return true when any criterion has source DETERMINISTIC
     */
    static boolean hasDeterministic(AttemptResultResponse result) {
        return hasDeterministicCriteria(result.criteria())
                || (result.rectification() != null
                        && hasDeterministicRectified(result.rectification().criteria()));
    }

    private static boolean hasDeterministicCriteria(List<AttemptCriterionResponse> criteria) {
        return criteria != null && criteria.stream().anyMatch(c -> c.source() == CriterionSource.DETERMINISTIC);
    }

    private static boolean hasDeterministicRectified(List<AttemptRectifiedCriterionResponse> criteria) {
        return criteria != null && criteria.stream().anyMatch(c -> c.source() == CriterionSource.DETERMINISTIC);
    }

    /**
     * Applies localized texts to deterministic criteria in both breakdowns.
     *
     * @param result academic result containing stored criteria
     * @param detail Practical correction detail fetched with Accept-Language
     * @return result with localized criteria, or unchanged when none apply
     */
    static AttemptResultResponse apply(AttemptResultResponse result, PracticalCorrectionDetailResponse detail) {
        if (!hasDeterministic(result)) {
            return result;
        }
        Map<String, Texts> localized = localizedOf(detail);
        if (localized.isEmpty()) {
            return result;
        }
        List<AttemptCriterionResponse> updatedCriteria = hasDeterministicCriteria(result.criteria())
                ? result.criteria().stream().map(criterion -> overlay(criterion, localized)).toList()
                : result.criteria();
        AttemptRectificationSummaryResponse updatedRectification =
                overlayRectification(result.rectification(), localized);
        return withCriteriaAndRectification(result, updatedCriteria, updatedRectification);
    }

    private static AttemptRectificationSummaryResponse overlayRectification(
            AttemptRectificationSummaryResponse rectification, Map<String, Texts> localized) {
        if (rectification == null || !hasDeterministicRectified(rectification.criteria())) {
            return rectification;
        }
        List<AttemptRectifiedCriterionResponse> updated = rectification.criteria().stream()
                .map(criterion -> overlayRectified(criterion, localized))
                .toList();
        return new AttemptRectificationSummaryResponse(
                rectification.resultRevision(),
                rectification.source(),
                rectification.sourceRevision(),
                rectification.sourceQuality(),
                rectification.rectifiedAt(),
                updated,
                rectification.status(),
                rectification.requiredMinimumsMet());
    }

    private static AttemptRectifiedCriterionResponse overlayRectified(
            AttemptRectifiedCriterionResponse criterion, Map<String, Texts> localized) {
        if (criterion.source() != CriterionSource.DETERMINISTIC) {
            return criterion;
        }
        Texts texts = localized.get(criterion.criterionId());
        if (texts == null) {
            return criterion;
        }
        return new AttemptRectifiedCriterionResponse(
                criterion.criterionId(),
                texts.label() != null ? texts.label() : criterion.label(),
                texts.description() != null ? texts.description() : criterion.description(),
                criterion.source(),
                criterion.weight(),
                criterion.effectiveWeight(),
                criterion.notApplicable(),
                criterion.minimum(),
                criterion.minimumMet(),
                criterion.score(),
                criterion.contribution(),
                criterion.feedback(),
                texts.scoringGuidance() != null ? texts.scoringGuidance() : criterion.scoringGuidance(),
                criterion.feedbackLanguage(),
                criterion.kind(),
                criterion.capped());
    }

    private static AttemptCriterionResponse overlay(AttemptCriterionResponse criterion, Map<String, Texts> localized) {
        if (criterion.source() != CriterionSource.DETERMINISTIC) {
            return criterion;
        }
        Texts texts = localized.get(criterion.criterionId());
        if (texts == null) {
            return criterion;
        }
        return new AttemptCriterionResponse(
                criterion.criterionId(),
                texts.label() != null ? texts.label() : criterion.label(),
                texts.description() != null ? texts.description() : criterion.description(),
                criterion.source(),
                criterion.weight(),
                criterion.effectiveWeight(),
                criterion.notApplicable(),
                criterion.minimum(),
                criterion.minimumMet(),
                criterion.score(),
                criterion.contribution(),
                criterion.feedback(),
                texts.scoringGuidance() != null ? texts.scoringGuidance() : criterion.scoringGuidance(),
                criterion.feedbackLanguage());
    }

    private static Map<String, Texts> localizedOf(PracticalCorrectionDetailResponse detail) {
        if (detail == null || detail.gradingPlan() == null) {
            return Map.of();
        }
        Map<String, Texts> target = new HashMap<>();
        collect(detail.gradingPlan().path("items"), target);
        return target;
    }

    private static void collect(JsonNode array, Map<String, Texts> target) {
        if (array == null || !array.isArray()) {
            return;
        }
        for (JsonNode item : array) {
            if (item.isObject()) {
                mergeEntry(item, target);
            }
        }
    }

    private static void mergeEntry(JsonNode item, Map<String, Texts> target) {
        String id = textOrNull(item, "item_id");
        if (id == null || id.isBlank()) {
            return;
        }
        String label = textOrNull(item, "label");
        String description = textOrNull(item, "description");
        String scoringGuidance = textOrNull(item, "scoring_guidance");
        if (label != null || description != null || scoringGuidance != null) {
            target.merge(id, new Texts(label, description, scoringGuidance), Texts::preferExisting);
        }
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() ? value.asText() : null;
    }

    private static AttemptResultResponse withCriteriaAndRectification(
            AttemptResultResponse result,
            List<AttemptCriterionResponse> criteria,
            AttemptRectificationSummaryResponse rectification) {
        return new AttemptResultResponse(result.attemptId(), result.challengeId(), result.studentId(), result.courseId(),
                result.attemptNumber(), result.category(), result.status(), result.startedAt(), result.submittedAt(),
                result.completedAt(), result.resolutionDurationSeconds(), result.score(), result.verdict(),
                result.coins(), result.experience(), result.maxExperience(), result.approvalThreshold(), result.maxScore(),
                result.thresholdInclusive(), result.requiredMinimumsMet(), result.closureReason(),
                result.correctionDeadline(), result.correctionId(), result.countedScore(), result.nodeId(),
                rectification, criteria, result.experienceBreakdown(), result.streaks(),
                result.reservedItems(), result.consumedItemIds(), result.provisioningPhase(), result.timeLimitMinutes(),
                result.lifeAtStake(), result.accountingSettlement(), result.accountingRejection(),
                result.rewardsSuppressionReason(), result.workspacePreparationError(),
                result.workspacePreparationHttpStatus());
    }

    private record Texts(String label, String description, String scoringGuidance) {
        Texts preferExisting(Texts fallback) {
            return new Texts(
                    label != null ? label : fallback.label(),
                    description != null ? description : fallback.description(),
                    scoringGuidance != null ? scoringGuidance : fallback.scoringGuidance());
        }
    }
}
