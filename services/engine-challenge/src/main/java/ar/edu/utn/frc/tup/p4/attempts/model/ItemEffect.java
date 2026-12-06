package ar.edu.utn.frc.tup.p4.attempts.model;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Item effect vocabulary; Accounting supplies every reward multiplier. */
public enum ItemEffect {
    /** Experience boost, the only experience code Accounting sends. */
    BOOST_XP,
    /** Coin boost, the only coin code Accounting sends. */
    BOOST_COINS,
    /** Defensive item that protects a life on failure. */
    ABSORB_FAILURE,
    /** Unknown effect, which changes no resources. */
    NONE;

    /** Whether this effect boosts coins.
     * @return whether a coin multiplier is required
     */
    public boolean isCoinMultiplier() {
        return this == BOOST_COINS;
    }

    /** Whether this effect boosts experience.
     * @return whether an experience multiplier is required
     */
    public boolean isExperienceMultiplier() {
        return this == BOOST_XP;
    }

    /** Resolves an effect without guessing unknown names.
     * @param effect provider effect name
     * @return known effect or NONE
     */
    public static ItemEffect fromString(String effect) {
        if (effect == null || effect.isBlank()) {
            return NONE;
        }
        try {
            return ItemEffect.valueOf(effect.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return NONE;
        }
    }

    /** Reads historical effect-only snapshots for non-reward decisions.
     * @param effectList stored comma-separated effects
     * @return effects in stored order
     */
    public static List<ItemEffect> fromCommaSeparated(String effectList) {
        if (effectList == null || effectList.isBlank()) {
            return List.of();
        }
        return Arrays.stream(effectList.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(ItemEffect::fromString)
                .toList();
    }
}
