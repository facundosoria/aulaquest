package ar.edu.utn.frc.tup.p4.attempts.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/** Accounting item facts frozen together at reservation.
 * @param itemInstanceId reserved instance
 * @param effect provider effect code
 * @param multiplier provider factor, required for reward boosts
 */
public record ReservedItemSnapshot(
        @JsonProperty("item_instance_id")
        UUID itemInstanceId,
        String effect,
        BigDecimal multiplier) {

    /** Decimal scale supported by the stored breakdown factor. */
    private static final int MULTIPLIER_SCALE = 2;
    /** Largest factor representable by the stored breakdown. */
    private static final BigDecimal MAX_MULTIPLIER = new BigDecimal("9999.99");

    /** Rejects incomplete boosts instead of inventing a reward factor. */
    public ReservedItemSnapshot {
        ItemEffect type = ItemEffect.fromString(effect);
        if ((type.isExperienceMultiplier() || type.isCoinMultiplier())
                && (multiplier == null || multiplier.compareTo(BigDecimal.ONE) <= 0
                || multiplier.stripTrailingZeros().scale() > MULTIPLIER_SCALE
                || multiplier.compareTo(MAX_MULTIPLIER) > 0)) {
            throw new IllegalArgumentException("Accounting must supply a valid multiplier for " + effect);
        }
    }

    /** Parses the frozen effect name.
     * @return effect classification, without a default multiplier
     */
    public ItemEffect type() {
        return ItemEffect.fromString(effect);
    }

    /** Applies the frozen factor when this is an XP boost.
     * @param experience amount before this item
     * @return rounded whole XP
     */
    public int applyExperience(int experience) {
        return type().isExperienceMultiplier()
                ? BigDecimal.valueOf(experience).multiply(multiplier).setScale(0, RoundingMode.HALF_UP).intValueExact()
                : experience;
    }

    /** Applies the frozen factor when this is a coin boost.
     * @param coins amount before this item
     * @return multiplied coins, rounded by the reward rule
     */
    public BigDecimal applyCoins(BigDecimal coins) {
        return type().isCoinMultiplier() ? coins.multiply(multiplier) : coins;
    }
}
