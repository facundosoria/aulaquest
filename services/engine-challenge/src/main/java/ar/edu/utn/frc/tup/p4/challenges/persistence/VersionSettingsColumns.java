package ar.edu.utn.frc.tup.p4.challenges.persistence;

import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.util.Arrays;
import java.util.List;

/** Maps the G09-HU37 settings to and from their {@code challenge_version} columns. */
final class VersionSettingsColumns {
    /** Separator of the stored item effect list. */
    private static final String SEPARATOR = ",";

    private VersionSettingsColumns() {
    }

    /** Reads the settings of a stored version; NULL columns take their defaults.
     * @param row stored version
     * @return normalized settings
     */
    static ChallengeSettings read(ChallengeVersionEntity row) {
        return new ChallengeSettings(row.getLatePolicy(),
                row.getLatePenaltyPercent(), row.getTimeLimitMinutes(), row.getOnTimeLimit(), row.getCooldownMinutes(),
                row.getGradingMode(), row.getMaxScore(), row.getThresholdInclusive(), row.getScoreRounding(),
                row.getCountedAttempt(), row.getCoins(), row.getXp(),
                row.getQualityVariationEnabled(), row.getAiAdjustmentEnabled(), row.getItemsAllowed(),
                effects(row.getAllowedItemEffects()), row.getMaxItemsPerAttempt(),
                row.getLlmAllowed(), row.getLlmComplexity(), storedTutor(row),
                row.getResultsVisibility(), row.getCorrectionRelease()).normalized();
    }

    /** Writes normalized settings into a version row.
     * @param row version being written
     * @param settings normalized settings
     */
    static void write(ChallengeVersionEntity row, ChallengeSettings settings) {
        row.setLatePolicy(settings.latePolicy());
        row.setLatePenaltyPercent(settings.latePenaltyPercent());
        row.setTimeLimitMinutes(settings.timeLimitMinutes());
        row.setOnTimeLimit(settings.onTimeLimit());
        row.setCooldownMinutes(settings.cooldownMinutes());
        row.setGradingMode(settings.gradingMode());
        row.setMaxScore(settings.maxScore());
        row.setThresholdInclusive(settings.thresholdInclusive());
        row.setScoreRounding(settings.scoreRounding());
        row.setCountedAttempt(settings.countedAttempt());
        row.setCoins(settings.coins());
        row.setXp(settings.xp());
        row.setQualityVariationEnabled(settings.qualityVariationEnabled());
        row.setAiAdjustmentEnabled(settings.aiAdjustmentEnabled());
        row.setItemsAllowed(settings.itemsAllowed());
        row.setAllowedItemEffects(String.join(SEPARATOR, settings.allowedItemEffects()));
        row.setMaxItemsPerAttempt(settings.maxItemsPerAttempt());
        row.setLlmAllowed(settings.llmAllowed());
        row.setLlmComplexity(settings.llmComplexity());
        row.setTutorMode(settings.tutorMode());
        row.setAssessmentAiCeiling(settings.tutorMode());
        row.setResultsVisibility(settings.resultsVisibility());
        row.setCorrectionRelease(settings.correctionRelease());
    }

    /** Tutor mode of a stored row: the column, else the legacy ceiling.
     * @param row stored version
     * @return the tutor mode, or null when the row has neither column set
     */
    private static AiPolicy storedTutor(ChallengeVersionEntity row) {
        return row.getTutorMode() != null ? row.getTutorMode() : row.getAssessmentAiCeiling();
    }

    private static List<String> effects(String column) {
        if (column == null || column.isBlank()) {
            return List.of();
        }
        return Arrays.stream(column.split(SEPARATOR)).map(String::trim).filter(effect -> !effect.isEmpty()).toList();
    }
}
