package ar.edu.utn.frc.tup.p4.shared.domain.enums;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Item effects permitted for use within a challenge attempt.
 * <p>
 * Supports both Accounting wire codes and local alias vocabulary. Aliases stay
 * as the authoring screen saved them; the translation into Accounting wire
 * codes happens in the market integration adapter when a provider request is
 * built, because Accounting matches effect codes exactly.
 */
public enum AllowedItemEffect {
    /** Shield: a failed attempt keeps the life (Accounting wire code). */
    ABSORB_FAILURE("ABSORB_FAILURE"),
    /** Multiplies experience by 1.50. Mercado publishes no such code. */
    XP_MULTIPLIER("XP_MULTIPLIER"),
    /** Multiplies coins by 2.00. Mercado publishes no such code. */
    COIN_MULTIPLIER("COIN_MULTIPLIER"),
    /** Shield alias published by Mercado as ABSORB_FAILURE. */
    SHIELD("ABSORB_FAILURE"),
    /**
     * XP boost alias. Mercado publishes the boost effect as BOOST_XP, so the
     * alias and the stored code are the same string.
     */
    BOOST_XP("BOOST_XP"),
    /**
     * Coins boost alias. Mercado publishes the boost effect as BOOST_COINS, so
     * the alias and the stored code are the same string.
     */
    BOOST_COINS("BOOST_COINS");

    /** Fast lookup mapping by upper-case enum constant name. */
    private static final Map<String, AllowedItemEffect> LOOKUP;

    static {
        Map<String, AllowedItemEffect> map = new HashMap<>();
        for (AllowedItemEffect effect : values()) {
            map.put(effect.name().toUpperCase(Locale.ROOT), effect);
        }
        LOOKUP = Map.copyOf(map);
    }

    /** Effect code Accounting stores on the item and matches in a filter. */
    private final String accountingEffectCode;

    AllowedItemEffect(String effectCode) {
        this.accountingEffectCode = effectCode;
    }

    /**
     * Returns the Accounting wire code this effect is stored as.
     *
     * @return the Accounting effect code
     */
    public String accountingCode() {
        return accountingEffectCode;
    }

    /**
     * Returns the canonical authoring alias for this item effect.
     * Maps legacy wire names and aliases to the standard authoring terms.
     *
     * @return canonical alias name
     */
    public String canonicalAlias() {
        return switch (this) {
            case ABSORB_FAILURE, SHIELD -> "SHIELD";
            case XP_MULTIPLIER, BOOST_XP -> "BOOST_XP";
            case COIN_MULTIPLIER, BOOST_COINS -> "BOOST_COINS";
        };
    }

    /**
     * Finds the enum instance by name in a case-insensitive manner.
     *
     * @param name effect identifier or alias name
     * @return optional containing the matching instance, or empty if absent
     */
    public static Optional<AllowedItemEffect> find(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(LOOKUP.get(name.trim().toUpperCase(Locale.ROOT)));
    }

    /**
     * Resolves the canonical authoring alias for a given effect name or code.
     * If the name is unknown, the trimmed name is returned unchanged.
     *
     * @param effectName effect name or alias to canonicalize
     * @return canonical alias string
     */
    public static String canonicalAliasOf(String effectName) {
        if (effectName == null || effectName.isBlank()) {
            return effectName;
        }
        return find(effectName)
                .map(AllowedItemEffect::canonicalAlias)
                .orElseGet(effectName::trim);
    }
}
