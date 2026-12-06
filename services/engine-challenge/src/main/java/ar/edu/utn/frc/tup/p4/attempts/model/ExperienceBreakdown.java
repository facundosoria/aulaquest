package ar.edu.utn.frc.tup.p4.attempts.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * Awarded experience split into the rubric rows that produced it and the modifiers that moved it.
 *
 * <p>Both parts are frozen at closure. The identity {@code total = sum(rows) + sum(modifiers)}
 * holds for every breakdown this rule produces, which is what makes a closed award explainable
 * after the reward rules change.
 *
 * @param total experience actually awarded by the attempt
 * @param totalCoinsAwarded coins actually awarded by the attempt, matching attempt.coins
 * @param rows rubric rows and the experience each one contributed
 * @param modifiers reward rules that changed the experience after the rows were split
 */
@SuppressWarnings("PMD.CommentSize")
public record ExperienceBreakdown(int total, BigDecimal totalCoinsAwarded, List<Row> rows, List<Modifier> modifiers) {

    /** Row identifier used when the correction reported no rubric breakdown. */
    public static final String BASE_ROW = "base";

    /** Modifier type of the tutor usage adjustment. */
    public static final String AI_ADJUSTMENT = "AI_ADJUSTMENT";

    /** Modifier type of the rule that reserves the maximum for a perfect grade. */
    public static final String CAP = "CAP";

    /** Modifier type of an equipped experience boost item. */
    public static final String ITEM_XP_BOOST = "ITEM_XP_BOOST";

    /** Modifier type of an equipped coin boost item; it changes no XP. */
    public static final String ITEM_COINS_BOOST = "ITEM_COINS_BOOST";

    /** Modifier type of the daily streak percentage boost. */
    public static final String DAILY_STREAK_BOOST = "DAILY_STREAK_BOOST";

    /** Modifier type of the challenge streak percentage boost. */
    public static final String CHALLENGE_STREAK_BOOST = "CHALLENGE_STREAK_BOOST";

    /** Modifier type of the daily goal reached bonus. */
    public static final String DAILY_GOAL = "DAILY_GOAL";

    /** Modifier type of the daily streak bonus. */
    public static final String DAILY_STREAK = "DAILY_STREAK";

    /** Modifier type of the challenge streak bonus. */
    public static final String CHALLENGE_STREAK = "CHALLENGE_STREAK";

    /** Modifier type of the retry penalty for earlier failed attempts. */
    public static final String RETRY_PENALTY = "RETRY_PENALTY";

    /** Modifier type of the retry penalty for confirmed lost lives. */
    public static final String LIFE_LOSS_PENALTY = "LIFE_LOSS_PENALTY";

    /** Modifier type of the retry penalty for recoveries the series required. */
    public static final String RECOVERY_PENALTY = "RECOVERY_PENALTY";

    /**
     * Backward-compatible constructor for breakdowns without a coin award.
     *
     * @param totalXp experience actually awarded
     * @param rubricRows rubric rows
     * @param appliedModifiers applied modifiers
     */
    public ExperienceBreakdown(int totalXp, List<Row> rubricRows, List<Modifier> appliedModifiers) {
        this(totalXp, null, rubricRows, appliedModifiers);
    }

    /**
     * One rubric row and the experience it contributed.
     *
     * @param rowId published identifier: the criterion id prefixed with {@code criterion-}, or {@code base}
     * @param xpAwarded experience contributed by the row
     */
    public record Row(String rowId, BigDecimal xpAwarded) {
    }

    /**
     * One reward rule that changed the experience after the rows were split.
     *
     * @param type modifier type
     * @param aiUsageScore tutor usage score, only for {@link #AI_ADJUSTMENT}
     * @param effect item effect name, only for item boosts
     * @param multiplier frozen Accounting factor, only for item boosts
     * @param bonusXp experience the rule added, negative when it removed
     * @param streakLength streak length or goal count when the modifier was awarded
     * @param bonusCoins coins the modifier added, for coin item boosts and streak bonuses
     * @param boostPercent percentage the streak boost applied, only for streak boosts
     * @param occurrences counted facts, only for retry penalties
     * @param penaltyPercent percentage the retry penalty applied, only for retry penalties
     * @param capped whether the maximum penalty reduced this component, only for retry penalties
     */
    public record Modifier(String type, BigDecimal aiUsageScore, String effect, BigDecimal multiplier,
                           int bonusXp, Integer streakLength, BigDecimal bonusCoins, Integer boostPercent,
                           Integer occurrences, Integer penaltyPercent, Boolean capped) {


        /**
         * Backward-compatible constructor for modifiers without streak attributes.
         *
         * @param modifierType modifier type
         * @param usageScore tutor usage score
         * @param effectName item effect name
         * @param itemMultiplier item multiplier
         * @param xpDelta experience added or removed
         */
        public Modifier(String modifierType, BigDecimal usageScore, String effectName, BigDecimal itemMultiplier, int xpDelta) {
            this(modifierType, usageScore, effectName, itemMultiplier, xpDelta, null, null, null, null, null, null);
        }
    }

    /**
     * Rubric contribution available to split the awarded experience across rows.
     *
     * @param criterionId identifier of the rubric criterion
     * @param contribution weighted contribution reported by the correction
     */
    public record CriterionShare(String criterionId, BigDecimal contribution) {
    }

    /** Practical evaluation contribution available to split experience across dimensions.
     * @param dimension dimension identifier
     * @param contribution weighted contribution reported by the correction
     */
    public record DimensionShare(String dimension, BigDecimal contribution) {
    }

    /** Creates a breakdown that awards nothing and explains nothing.
     * @return empty breakdown
     */
    public static ExperienceBreakdown none() {
        return new ExperienceBreakdown(0, List.of(), List.of());
    }
}
