package ar.edu.utn.frc.tup.p4.administration.services.impl;

import java.util.Locale;

/**
 * Structure rules of the global parameters (US-01 CA4), reached by the rule
 * name of the parameter definition: {@link DifficultyXpRules},
 * {@link CatalogAmountRules}, {@link LevelCurveRules}, {@link LivesRules}
 * and {@link Par14ToleranceRules}.
 */
public final class StructureRules {

    /** Constants and static rules only: it must not be instantiated. */
    private StructureRules() {
    }

    /**
     * Validates a structured value against a canonical rule name (difficulty_xp,
     * catalog_amount, level_curve, lives, tolerance).
     *
     * @param ruleName canonical rule name
     * @param key parameter key
     * @param value new value
     */
    public static void validateByRule(String ruleName, String key, Object value) {
        if (ruleName == null) {
            return;
        }
        switch (ruleName.toLowerCase(Locale.ROOT)) {
            case "difficulty_xp" -> DifficultyXpRules.validate(key, value);
            case "catalog_amount" -> CatalogAmountRules.validate(key, value);
            case "level_curve" -> LevelCurveRules.validate(key, value);
            case "lives" -> LivesRules.validate(key, value);
            case "tolerance" -> Par14ToleranceRules.validate(key, value);
            default -> throw new IllegalArgumentException("Unknown structure rule: " + ruleName);
        }
    }
}
