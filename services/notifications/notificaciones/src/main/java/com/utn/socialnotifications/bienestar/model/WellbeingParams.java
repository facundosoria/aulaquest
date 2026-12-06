package com.utn.socialnotifications.bienestar.model;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Immutable snapshot of the configuration parameters, read once per calculation.
 *
 * @param weights component weights.
 * @param baseThresholds limits used on a first calculation.
 * @param hysteresis transitions required once a previous state exists.
 * @param windows sizing of the constancy and AI windows.
 * @param messageRules gaps, rotation and frequency rules for messages and notifications.
 * @param zoneId zone that defines the calendar week boundaries.
 * @param version configuration version, stamped into the result for traceability.
 */
@SuppressWarnings("PMD.CommentSize")
public record WellbeingParams(
        Weights weights,
        BaseThresholds baseThresholds,
        Hysteresis hysteresis,
        Windows windows,
        MessageRules messageRules,
        String zoneId,
        long version) {

    /**
     * Validates the snapshot.
     *
     * @param weights component weights.
     * @param baseThresholds first-calculation limits.
     * @param hysteresis transition thresholds.
     * @param windows window sizing.
     * @param messageRules message rules.
     * @param zoneId week zone.
     * @param version configuration version.
     */
    public WellbeingParams {
        Objects.requireNonNull(weights, "weights must not be null");
        Objects.requireNonNull(baseThresholds, "baseThresholds must not be null");
        Objects.requireNonNull(hysteresis, "hysteresis must not be null");
        Objects.requireNonNull(windows, "windows must not be null");
        Objects.requireNonNull(messageRules, "messageRules must not be null");
        Objects.requireNonNull(zoneId, "zoneId must not be null");
    }

    /**
     * Builds the snapshot from the stored configuration row.
     *
     * @param config stored configuration.
     * @return immutable parameters.
     */
    public static WellbeingParams from(final WellbeingConfig config) {
        Objects.requireNonNull(config, "config must not be null");
        return new WellbeingParams(
                new Weights(config.getWeightProgress(), config.getWeightXp(),
                        config.getWeightLivesConstancy(), config.getWeightAi()),
                new BaseThresholds(config.getBaseSadMax(), config.getBaseHappyMin()),
                new Hysteresis(config.getHysteresisUpToNeutral(), config.getHysteresisDownToSad(),
                        config.getHysteresisUpToHappy(), config.getHysteresisDownToNeutral()),
                new Windows(config.getConstancyWeeks(), config.getAiRecentScores()),
                new MessageRules(config.getSpecificMessageMinGap(), config.getVariantsRemembered(),
                        config.getMaxNotificationsPerWeek(), config.getRecalcDebounceSeconds(),
                        config.getPromotionPercentileMin()),
                config.getZoneId(),
                config.getVersion());
    }

    /**
     * Component weights of the score.
     *
     * @param progress weight of the progress component.
     * @param xp weight of the experience component.
     * @param livesConstancy weight of the lives and constancy component.
     * @param ai weight of the AI usage component.
     */
    public record Weights(BigDecimal progress, BigDecimal xp, BigDecimal livesConstancy, BigDecimal ai) {

        /**
         * Validates the weights.
         *
         * @param progress progress weight.
         * @param xp experience weight.
         * @param livesConstancy lives and constancy weight.
         * @param ai AI usage weight.
         */
        public Weights {
            Objects.requireNonNull(progress, "progress must not be null");
            Objects.requireNonNull(xp, "xp must not be null");
            Objects.requireNonNull(livesConstancy, "livesConstancy must not be null");
            Objects.requireNonNull(ai, "ai must not be null");
        }
    }

    /**
     * Limits used to resolve the state on a first calculation.
     *
     * @param sadMax highest score still sad.
     * @param happyMin lowest score already happy.
     */
    public record BaseThresholds(int sadMax, int happyMin) {
    }

    /**
     * Thresholds required to move between states once a previous state exists.
     *
     * @param upToNeutral score needed to move up from sad to neutral.
     * @param downToSad score below which neutral falls back to sad.
     * @param upToHappy score needed to move up from neutral to happy.
     * @param downToNeutral score below which happy falls back to neutral.
     */
    public record Hysteresis(int upToNeutral, int downToSad, int upToHappy, int downToNeutral) {
    }

    /**
     * Sizing of the sliding windows.
     *
     * @param constancyWeeks number of calendar weeks of the constancy window.
     * @param aiRecentScores number of recent AI scores averaged.
     */
    public record Windows(int constancyWeeks, int aiRecentScores) {
    }

    /**
     * Rules that shape messages and notifications.
     *
     * @param specificMessageMinGap minimum gap between notes to keep a specific message.
     * @param variantsRemembered shown variants excluded by the rotation.
     * @param maxNotificationsPerWeek cap per week, student and course.
     * @param recalcDebounceSeconds delay to group consecutive events.
     * @param promotionPercentileMin minimum percentile for the promotion message; null keeps it off.
     */
    public record MessageRules(int specificMessageMinGap, int variantsRemembered,
                               int maxNotificationsPerWeek, int recalcDebounceSeconds,
                               Integer promotionPercentileMin) {
    }
}
