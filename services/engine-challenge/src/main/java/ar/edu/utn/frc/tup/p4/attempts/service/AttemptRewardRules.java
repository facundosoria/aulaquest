package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ScoreRounding;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.ItemEffect;
import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import ar.edu.utn.frc.tup.p4.attempts.model.LlmComplexity;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/** Pure academic verdict and attempt reward rules. */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public class AttemptRewardRules {
    /** Fallback approval threshold for historical challenge versions. */
    public static final int DEFAULT_APPROVAL_THRESHOLD = 60;
    /** Decimal scale for published coin rewards. */
    private static final int COIN_SCALE = 2;
    /** Rounds a score using the configured rounding mode (G09-HU40).
     * @param score corrector score, where {@code null} means zero
     * @param rounding configured rounding mode; {@code null} defaults to HALF_UP
     * @return rounded score
     */
    public BigDecimal roundedScore(BigDecimal score, ScoreRounding rounding) {
        return AttemptGradingPolicy.roundedScore(score, rounding);
    }

    /** Resolves default coins applying item effects when passed.
     * LLM attempts grant XP only and never coins.
     * @param verdict academic verdict
     * @param baseCoins frozen or configured coin amount
     * @param category attempt category
     * @param itemEffects equipped item effects to apply
     * @return coins awarded with two decimal places
     */
    public BigDecimal coins(
            AcademicResultStatus verdict,
            int baseCoins,
            ChallengeCategory category,
            List<ReservedItemSnapshot> itemEffects) {
        if (verdict != AcademicResultStatus.PASSED
                || category == ChallengeCategory.RECOVERY
                || category == ChallengeCategory.LLM) {
            return BigDecimal.ZERO.setScale(COIN_SCALE, RoundingMode.HALF_UP);
        }
        BigDecimal base = BigDecimal.valueOf(baseCoins).setScale(COIN_SCALE, RoundingMode.HALF_UP);
        return applyItemCoins(base, itemEffects).setScale(COIN_SCALE, RoundingMode.HALF_UP);
    }

    /** Resolves coins considering challenge version settings or the frozen snapshot default (G09-HU42).
     * @param verdict academic verdict
     * @param settings challenge settings from the pinned version
     * @param snapshotCoins frozen default coins when settings or coins are absent
     * @param category attempt category
     * @param itemEffects equipped item effects to apply
     * @return coins awarded with two decimal places
     */
    public BigDecimal coins(
            AcademicResultStatus verdict,
            ChallengeSettings settings,
            int snapshotCoins,
            ChallengeCategory category,
            List<ReservedItemSnapshot> itemEffects) {
        int baseCoins = (settings != null && settings.coins() != null)
                ? settings.coins()
                : snapshotCoins;
        return coins(verdict, baseCoins, category, itemEffects);
    }

    /** Adds the coin-item explanation to a passed attempt's XP breakdown.
     * @param breakdown calculated XP explanation
     * @param items frozen Accounting items
     * @param awardedCoins final item-adjusted coins
     * @param settings pinned challenge settings
     * @param snapshotCoins frozen default coin amount
     * @param category attempt category
     * @return breakdown with the coin modifier when applicable
     */
    ExperienceBreakdown withCoinBoost(ExperienceBreakdown breakdown, List<ReservedItemSnapshot> items,
            BigDecimal awardedCoins, ChallengeSettings settings, int snapshotCoins, ChallengeCategory category) {
        ReservedItemSnapshot boost = items.stream().filter(item -> item.type().isCoinMultiplier())
                .findFirst().orElse(null);
        if (boost == null || category == ChallengeCategory.LLM) {
            return breakdown;
        }
        BigDecimal withoutItem = coins(AcademicResultStatus.PASSED, settings, snapshotCoins, category, List.of());
        List<ExperienceBreakdown.Modifier> modifiers = new ArrayList<>(breakdown.modifiers());
        modifiers.add(new ExperienceBreakdown.Modifier(ExperienceBreakdown.ITEM_COINS_BOOST,
                null, boost.effect(), boost.multiplier(), 0, null, awardedCoins.subtract(withoutItem), null, null, null, null));
        return new ExperienceBreakdown(breakdown.total(), awardedCoins, breakdown.rows(), modifiers);
    }

    /** Resolves the PAR-01 or PAR-02 maximum with an optional node difficulty override (#403).
     * @param parameters frozen reward parameters
     * @param category attempt category
     * @param difficulty difficulty of the pinned version
     * @param complexity resolved LLM complexity, null falls back to the difficulty
     * @param nodeDifficulty frozen difficulty override from the node, if any
     * @return resolved maximum base XP
     */
    public int difficultyMaximum(
            AttemptRewardParametersSnapshot parameters,
            ChallengeCategory category,
            ChallengeDifficulty difficulty,
            LlmComplexity complexity,
            String nodeDifficulty) {
        Objects.requireNonNull(parameters, "parameters");
        return baseExperience(parameters, category, difficulty, complexity, null, nodeDifficulty);
    }

    /** Whether a passed recovery attempt grants one life.
     * @param category attempt category
     * @param verdict academic verdict
     * @return whether one life is granted
     */
    public boolean grantsLife(ChallengeCategory category, AcademicResultStatus verdict) {
        return category == ChallengeCategory.RECOVERY && verdict == AcademicResultStatus.PASSED;
    }

    /** Whether a failed normal attempt costs one life, considering protective item effects.
     * LLM attempts never consume lives.
     * @param category attempt category
     * @param verdict academic verdict
     * @param effects equipped item effects
     * @return whether one life is lost
     */
    public boolean costsLife(
            ChallengeCategory category,
            AcademicResultStatus verdict,
            List<ItemEffect> effects) {
        if (category == ChallengeCategory.RECOVERY
                || category == ChallengeCategory.LLM
                || verdict != AcademicResultStatus.FAILED) {
            return false;
        }
        return effects == null || !effects.contains(ItemEffect.ABSORB_FAILURE);
    }

    private int baseExperience(AttemptRewardParametersSnapshot parameters, ChallengeCategory category,
            ChallengeDifficulty difficulty, LlmComplexity complexity, Integer configuredXp, String nodeDifficulty) {
        if (configuredXp != null) {
            return configuredXp;
        }
        if (category == ChallengeCategory.LLM) {
            LlmComplexity effective = complexity != null ? complexity : LlmComplexity.fromDifficulty(difficulty);
            return parameters.personalizedXpByComplexity().get(effective.key());
        }
        if (nodeDifficulty != null && parameters.hasDifficulty(nodeDifficulty)) {
            return parameters.xpFor(nodeDifficulty);
        }
        return parameters.xpFor(difficultyKey(difficulty));
    }

    private String difficultyKey(ChallengeDifficulty difficulty) {
        if (difficulty == null) {
            return CourseParameters.DIFFICULTY_EASY;
        }
        return switch (difficulty) {
            case BASIC -> CourseParameters.DIFFICULTY_EASY;
            case MEDIUM -> CourseParameters.DIFFICULTY_MEDIUM;
            case ADVANCED -> CourseParameters.DIFFICULTY_HARD;
        };
    }

    private static BigDecimal applyItemCoins(BigDecimal baseCoins, List<ReservedItemSnapshot> itemEffects) {
        if (itemEffects == null) {
            return baseCoins;
        }
        BigDecimal result = baseCoins;
        boolean coinMultiplierApplied = false;
        for (ReservedItemSnapshot effect : itemEffects) {
            if (effect != null && shouldApplyCoins(effect, coinMultiplierApplied)) {
                result = effect.applyCoins(result);
                if (effect.type().isCoinMultiplier()) {
                    coinMultiplierApplied = true;
                }
            }
        }
        return result;
    }

    private static boolean shouldApplyCoins(ReservedItemSnapshot effect, boolean coinMultiplierApplied) {
        return !effect.type().isCoinMultiplier() || !coinMultiplierApplied;
    }
}
