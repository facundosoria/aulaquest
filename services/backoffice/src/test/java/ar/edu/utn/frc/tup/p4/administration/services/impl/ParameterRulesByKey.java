package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;

/**
 * Applies the value rule of each parameter key the way the global PUT did before the
 * validation service replaced it. It is the oracle of {@link ParameterValidationParityTest}
 * and the way the unit tests of the rule classes reach them by key.
 */
final class ParameterRulesByKey {

    /** Upper bound of PAR-20, grace window in hours (one week). */
    private static final int MAX_GRACE_HOURS = 168;

    /** Upper bound of PAR-22, AI challenges per student. */
    private static final int MAX_AI_CHALLENGES = 20;

    /** Upper bound of PAR-23, freshness threshold in minutes. */
    private static final int MAX_FRESHNESS_MINUTES = 120;

    /** Upper bound of PAR-27, trusted devices per user (0 turns the feature off). */
    private static final int MAX_TRUSTED_DEVICES = 10;

    /** The only scalar that is text. */
    private static final String TEXT_SCALAR_KEY = "PAR-15";
    private static final java.util.Set<String> INTEGER_KEYS = java.util.Set.of("PAR-04", "PAR-05", "PAR-06",
            "PAR-08", "PAR-10", "PAR-11", "PAR-13", "PAR-16", "PAR-17", "PAR-18", "PAR-19",
            "PAR-20", "PAR-22", "PAR-23", "PAR-24", "PAR-27");

    private ParameterRulesByKey() {
    }

    static void validate(String key, Object value) {
        if (value == null) {
            throw new InvalidParameterValueException("Parameter value cannot be null");
        }
        if (INTEGER_KEYS.contains(key) || TEXT_SCALAR_KEY.equals(key)) {
            validateScalar(key, value);
            return;
        }
        switch (key) {
            case "PAR-09" -> LevelCurveRules.validate(key, value);
            case "PAR-01", "PAR-02" -> DifficultyXpRules.validate(key, value);
            case "PAR-03", "PAR-07" -> CatalogAmountRules.validate(key, value);
            case "PAR-14" -> Par14ToleranceRules.validate(key, value);
            case "PAR-12" -> LivesRules.validate(key, value);
            case "PAR-26" -> EmailDomainRules.validate(key, value);
            default -> {
                // No rule: any non-null value is accepted.
            }
        }
    }

    private static void validateScalar(String key, Object value) {
        switch (key) {
            case "PAR-04", "PAR-05", "PAR-10", "PAR-11", "PAR-19" -> validatePercentage(key, value);
            case "PAR-06", "PAR-08", "PAR-13", "PAR-16", "PAR-17", "PAR-18", "PAR-24" ->
                    validatePositiveInteger(key, value);
            case "PAR-20" -> validateIntegerRange(key, value, 1, MAX_GRACE_HOURS);
            case "PAR-22" -> validateIntegerRange(key, value, 1, MAX_AI_CHALLENGES);
            case "PAR-23" -> validateIntegerRange(key, value, 1, MAX_FRESHNESS_MINUTES);
            case "PAR-27" -> validateIntegerRange(key, value, 0, MAX_TRUSTED_DEVICES);
            case "PAR-15" -> validateNonBlankString(key, value);
            default -> throw new IllegalStateException("Unsupported scalar parameter: " + key);
        }
    }

    private static double requireNumeric(String key, Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        throw new InvalidParameterValueException("Data type for " + key + " must be numeric");
    }

    private static void validatePercentage(String key, Object value) {
        double num = requireNumeric(key, value);
        if (num < 0 || num > ValueRulesSupport.MAX_PERCENTAGE || num != Math.floor(num)) {
            throw new InvalidParameterValueException(
                    ValueRulesSupport.VALUE_FOR + key + " must be an integer percentage between 0 and 100");
        }
    }

    private static void validatePositiveInteger(String key, Object value) {
        double num = requireNumeric(key, value);
        if (num <= 0 || num > Integer.MAX_VALUE || num != Math.floor(num)) {
            throw new InvalidParameterValueException(
                    ValueRulesSupport.VALUE_FOR + key + " must be an integer greater than 0");
        }
    }

    private static void validateIntegerRange(String key, Object value, int min, int max) {
        double num = requireNumeric(key, value);
        if (num < min || num > max || num != Math.floor(num)) {
            throw new InvalidParameterValueException(
                    ValueRulesSupport.VALUE_FOR + key + " must be an integer between " + min + " and " + max);
        }
    }

    private static void validateNonBlankString(String key, Object value) {
        if (!(value instanceof String str) || str.isBlank()) {
            throw new InvalidParameterValueException(
                    ValueRulesSupport.VALUE_FOR + key + " must be a non-blank string");
        }
    }
}
