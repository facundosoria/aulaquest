package ar.edu.utn.frc.tup.p4.attempts.model.experience;

import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import java.math.BigDecimal;

/** Extra fields a step publishes with the modifier that explains it.
 * @param aiUsageScore tutor usage score, only for the AI adjustment
 * @param item equipped experience boost, only for the item step
 * @param streakLength streak length or goal count, only for streak modifiers
 * @param bonusCoins coins the step added, only for streak bonuses
 * @param boostPercent percentage the step applied, only for streak boosts
 * @param penalty counted facts and applied share, only for retry penalties
 */
@SuppressWarnings("PMD.CommentSize")
public record ModifierDetails(BigDecimal aiUsageScore, ReservedItemSnapshot item, Integer streakLength,
                              BigDecimal bonusCoins, Integer boostPercent, PenaltyShare penalty) {

    /** Details of a step that carries nothing beyond its type and delta. */
    public static final ModifierDetails NONE = new ModifierDetails(null, null, null, null, null, null);

    /** Details of one retry penalty component.
     * @param share counted facts and applied percentage
     * @return the modifier details
     */
    public static ModifierDetails penalty(PenaltyShare share) {
        return new ModifierDetails(null, null, null, null, null, share);
    }

    /** Counted facts and the percentage a retry penalty component applied.
     * @param occurrences counted facts
     * @param percent percentage applied after the maximum
     * @param capped whether the maximum reduced the component
     */
    public record PenaltyShare(int occurrences, int percent, boolean capped) {
    }

    /** Details of the tutor usage adjustment.
     * @param usageScore tutor usage score
     * @return the modifier details
     */
    public static ModifierDetails ai(BigDecimal usageScore) {
        return new ModifierDetails(usageScore, null, null, null, null, null);
    }

    /** Details of an equipped experience boost.
     * @param boost item that explains the step
     * @return the modifier details
     */
    public static ModifierDetails item(ReservedItemSnapshot boost) {
        return new ModifierDetails(null, boost, null, null, null, null);
    }

    /** Details of a streak percentage boost.
     * @param streakLength streak length that granted the boost
     * @param boostPercent percentage the boost applied
     * @return the modifier details
     */
    public static ModifierDetails streakBoost(Integer streakLength, int boostPercent) {
        return new ModifierDetails(null, null, streakLength, null, boostPercent, null);
    }

    /** Details of a fixed streak bonus.
     * @param streakLength streak length or goal count of the bonus
     * @param bonusCoins coins the bonus added
     * @return the modifier details
     */
    public static ModifierDetails bonus(Integer streakLength, int bonusCoins) {
        return new ModifierDetails(null, null, streakLength, BigDecimal.valueOf(bonusCoins), null, null);
    }
}
