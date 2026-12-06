package ar.edu.utn.frc.tup.p4.challenges.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AllowedItemEffect;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CorrectionRelease;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ScoreRounding;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Configurable behavior of one challenge version (G09-HU37). Every option is optional: an absent
 * value takes the default that reproduces how challenges behaved before the option existed. Each
 * option is stored and versioned here; the story named in {@code docs/G09-HU37-CONFIGURACION-DESAFIO.md}
 * applies it.
 *
 * @param latePolicy what happens to a submission after the due date
 * @param latePenaltyPercent score penalty for a late submission, only with a penalty policy
 * @param timeLimitMinutes maximum attempt duration, absent when unlimited
 * @param onTimeLimit action when the time limit is reached, only with a time limit
 * @param cooldownMinutes minimum wait between attempts
 * @param gradingMode who grades the attempts
 * @param maxScore top of the score scale
 * @param thresholdInclusive legacy compatibility field; always true after normalization
 * @param scoreRounding rounding applied before the verdict
 * @param countedAttempt attempt that sets the challenge result
 * @param coins coins awarded on approval, absent to keep the mandatory/optional amount
 * @param xp experience on approval: flat on FLAT versions, maximum on MAX_PROPORTIONAL;
 *     absent keeps the PAR-01 amount
 * @param qualityVariationEnabled whether the PAR-04 quality and time variation applies
 * @param aiAdjustmentEnabled whether the PAR-05 AI bonus or penalty applies
 * @param itemsAllowed whether inventory items may be used; an empty effect list permits every effect
 * @param allowedItemEffects accepted item effects; empty permits every effect when items are enabled
 * @param maxItemsPerAttempt maximum items reserved per attempt, absent for no limit
 * @param llmAllowed whether the challenge admits an LLM variant
 * @param llmComplexity PAR-02 complexity of the LLM variant, absent when not set (a reward band, not an
 *     assistance level)
 * @param tutorMode AI tutor type the challenge grants by default to every node that uses it; requires
 *     {@code llmAllowed}, and an absent value on an llm-allowed challenge is SOCRATIC_TUTOR. A stored version
 *     that only has the deprecated exam ceiling reads it here
 * @param resultsVisibility when students see the score and the verdict
 * @param correctionRelease when students see the correction of a theoretical attempt
 */
@SuppressWarnings("PMD.CommentSize") // Checkstyle requires a tag for each record component.
public record ChallengeSettings(
        LatePolicy latePolicy,
        Integer latePenaltyPercent,
        Integer timeLimitMinutes,
        TimeLimitAction onTimeLimit,
        Integer cooldownMinutes,
        GradingMode gradingMode,
        Integer maxScore,
        Boolean thresholdInclusive,
        ScoreRounding scoreRounding,
        CountedAttempt countedAttempt,
        Integer coins,
        Integer xp,
        Boolean qualityVariationEnabled,
        Boolean aiAdjustmentEnabled,
        Boolean itemsAllowed,
        List<String> allowedItemEffects,
        Integer maxItemsPerAttempt,
        Boolean llmAllowed,
        String llmComplexity,
        AiPolicy tutorMode,
        ResultsVisibility resultsVisibility,
        CorrectionRelease correctionRelease) {

    /** Most items a challenge may reserve per attempt; the cap a node override falls back to. */
    public static final int MAX_ITEMS_PER_ATTEMPT = 3;
    /** Score scale used before the option existed. */
    public static final int DEFAULT_MAX_SCORE = 100;
    /** Default settings for a challenge version. */
    private static final ChallengeSettings DEFAULTS = new ChallengeSettings(LatePolicy.ACCEPT, null, null,
            null, 0, GradingMode.AUTOMATIC, DEFAULT_MAX_SCORE, true, ScoreRounding.HALF_UP, CountedAttempt.BEST,
            null, null, true, true, false, List.of(), null, true, null,
            AiPolicy.SOCRATIC_TUTOR, ResultsVisibility.ON_CORRECTION, CorrectionRelease.ON_PASS);

    /** Returns the settings of a challenge that configures nothing.
     * @return default settings
     */
    public static ChallengeSettings defaults() {
        return DEFAULTS;
    }

    /** Fills every absent option with its default and puts values in a comparable form.
     * @return equivalent settings with no absent option that has a default
     */
    public ChallengeSettings normalized() {
        return normalized(null);
    }

    /**
     * Fills absent options using the default for the owning challenge type.
     * @param defaultTimeLimitAction default when a time limit exists
     * @return normalized settings
     */
    public ChallengeSettings normalized(TimeLimitAction defaultTimeLimitAction) {
        List<String> normalizedEffects = canonicalEffects();
        boolean effectiveItemsAllowed = Boolean.TRUE.equals(itemsAllowed)
                || (itemsAllowed == null && !normalizedEffects.isEmpty());
        return new ChallengeSettings(or(latePolicy, DEFAULTS.latePolicy()), latePenaltyPercent,
                timeLimitMinutes, timeLimitAction(defaultTimeLimitAction), or(cooldownMinutes, DEFAULTS.cooldownMinutes()),
                or(gradingMode, DEFAULTS.gradingMode()), or(maxScore, DEFAULTS.maxScore()),
                DEFAULTS.thresholdInclusive(), or(scoreRounding, DEFAULTS.scoreRounding()),
                or(countedAttempt, DEFAULTS.countedAttempt()), coins, xp,
                or(qualityVariationEnabled, DEFAULTS.qualityVariationEnabled()),
                or(aiAdjustmentEnabled, DEFAULTS.aiAdjustmentEnabled()), effectiveItemsAllowed,
                normalizedEffects, maxItemsPerAttempt, or(llmAllowed, DEFAULTS.llmAllowed()),
                llmComplexity, normalizedTutor(), or(resultsVisibility, DEFAULTS.resultsVisibility()),
                or(correctionRelease, DEFAULTS.correctionRelease()));
    }


    /**
     * Returns the same settings with every AI-related option switched off: no LLM variant, no tutor
     * mode and no AI score adjustment. The IDE tutorial uses it so no request can leave the assistant
     * enabled for a challenge that exists only to teach the IDE.
     * @return equivalent settings with the AI disabled
     */
    public ChallengeSettings withAiDisabled() {
        return new ChallengeSettings(latePolicy, latePenaltyPercent, timeLimitMinutes, onTimeLimit,
                cooldownMinutes, gradingMode, maxScore, thresholdInclusive, scoreRounding, countedAttempt,
                coins, xp, qualityVariationEnabled, Boolean.FALSE, itemsAllowed, allowedItemEffects,
                maxItemsPerAttempt, Boolean.FALSE, null, null, resultsVisibility, correctionRelease);
    }

    /** Adds every option that differs from the previous settings.
     * @param previous settings before this edit, already normalized
     * @param changed fields changed so far; options that differ are added
     */
    public void collectChanges(ChallengeSettings previous, Set<VersionedField> changed) {
        availabilityChanges(previous, changed);
        gradingChanges(previous, changed);
        rewardChanges(previous, changed);
        accessChanges(previous, changed);
    }

    private void availabilityChanges(ChallengeSettings before, Set<VersionedField> changed) {
        track(changed, VersionedField.LATE_POLICY, before.latePolicy(), latePolicy);
        track(changed, VersionedField.LATE_PENALTY_PERCENT, before.latePenaltyPercent(), latePenaltyPercent);
        track(changed, VersionedField.TIME_LIMIT_MINUTES, before.timeLimitMinutes(), timeLimitMinutes);
        track(changed, VersionedField.ON_TIME_LIMIT, before.onTimeLimit(), onTimeLimit);
        track(changed, VersionedField.COOLDOWN_MINUTES, before.cooldownMinutes(), cooldownMinutes);
    }

    private void gradingChanges(ChallengeSettings before, Set<VersionedField> changed) {
        track(changed, VersionedField.GRADING_MODE, before.gradingMode(), gradingMode);
        track(changed, VersionedField.MAX_SCORE, before.maxScore(), maxScore);
        track(changed, VersionedField.SCORE_ROUNDING, before.scoreRounding(), scoreRounding);
        track(changed, VersionedField.COUNTED_ATTEMPT, before.countedAttempt(), countedAttempt);
    }

    private void rewardChanges(ChallengeSettings before, Set<VersionedField> changed) {
        track(changed, VersionedField.COINS, before.coins(), coins);
        track(changed, VersionedField.XP, before.xp(), xp);
        track(changed, VersionedField.QUALITY_VARIATION_ENABLED, before.qualityVariationEnabled(),
                qualityVariationEnabled);
        track(changed, VersionedField.AI_ADJUSTMENT_ENABLED, before.aiAdjustmentEnabled(), aiAdjustmentEnabled);
        track(changed, VersionedField.ITEMS_ALLOWED, before.itemsAllowed(), itemsAllowed);
        track(changed, VersionedField.ALLOWED_ITEM_EFFECTS, before.allowedItemEffects(), allowedItemEffects);
        track(changed, VersionedField.MAX_ITEMS_PER_ATTEMPT, before.maxItemsPerAttempt(), maxItemsPerAttempt);
    }

    private void accessChanges(ChallengeSettings before, Set<VersionedField> changed) {
        track(changed, VersionedField.LLM_ALLOWED, before.llmAllowed(), llmAllowed);
        track(changed, VersionedField.LLM_COMPLEXITY, before.llmComplexity(), llmComplexity);
        if (before.tutorMode() != null && tutorMode != null) {
            // A tutor mode that appears or disappears follows llm_allowed, which is tracked on its own.
            track(changed, VersionedField.TUTOR_MODE, before.tutorMode(), tutorMode);
        }
        track(changed, VersionedField.RESULTS_VISIBILITY, before.resultsVisibility(), resultsVisibility);
        track(changed, VersionedField.CORRECTION_RELEASE, before.correctionRelease(), correctionRelease);
    }

    private AiPolicy normalizedTutor() {
        if (!or(llmAllowed, DEFAULTS.llmAllowed())) {
            return null;
        }
        return or(tutorMode, DEFAULTS.tutorMode());
    }

    private TimeLimitAction timeLimitAction(TimeLimitAction defaultTimeLimitAction) {
        if (timeLimitMinutes == null) {
            return null;
        }
        return or(onTimeLimit, defaultTimeLimitAction);
    }

    private List<String> canonicalEffects() {
        if (allowedItemEffects == null) {
            return List.of();
        }
        return allowedItemEffects.stream()
                .filter(Objects::nonNull)
                .map(ChallengeSettings::toCanonicalAlias)
                .distinct()
                .sorted()
                .toList();
    }

    private static String toCanonicalAlias(String effectName) {
        return AllowedItemEffect.canonicalAliasOf(effectName);
    }

    private static <T> T or(T value, T fallback) {
        return value == null ? fallback : value;
    }

    private static void track(Set<VersionedField> changed, VersionedField field, Object before, Object after) {
        if (!Objects.equals(before, after)) {
            changed.add(field);
        }
    }
}
