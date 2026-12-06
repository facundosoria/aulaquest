package ar.edu.utn.frc.tup.p4.administration.services.impl;

import java.util.Set;

/**
 * Normalization of the global parameter values (US-01 CA4): whole numbers
 * are written as integers before the validation service checks them. The
 * checks live in the validation strategies.
 */
public final class ParameterValueRules {

    /** Structured keys whose numbers are all whole: XP, coins, prices and lives. */
    private static final Set<String> WHOLE_NUMBER_STRUCTURES =
            Set.of("PAR-01", "PAR-02", "PAR-03", "PAR-07", "PAR-09", "PAR-12");

    /** Constants and static rules only: it must not be instantiated. */
    private ParameterValueRules() {
    }

    /** Writes whole numbers as integers before validation.
     *
     * @param key parameter key, e.g. PAR-01
     * @param valueType scalar value type of the definition
     * @param value new value, free JSON
     * @return the value with its whole numbers written as integers
     */
    public static Object normalize(String key, String valueType, Object value) {
        if (value != null && ("INTEGER".equals(valueType) || WHOLE_NUMBER_STRUCTURES.contains(key))) {
            return ValueRulesSupport.wholeNumbersAsLong(value);
        }
        return value;
    }

    /** Retains structured parameter normalization for existing internal callers.
     *
     * @param key parameter key, e.g. PAR-01
     * @param value new value, free JSON
     * @return the value with its whole numbers written as integers
     */
    public static Object normalize(String key, Object value) {
        return normalize(key, null, value);
    }
}
