package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;

import java.util.Map;

/** Rule of the PAR-12 lives capacity (Skill Hub). */
final class LivesRules {

    /** Maximum allowed lives for PAR-12. */
    static final int MAX_ALLOWED_LIVES = 10;

    /** Constants and static rules only: it must not be instantiated. */
    private LivesRules() {
    }

    /**
     * Requires integer {@code initial_lives} and {@code max_lives} satisfying
     * {@code 0 <= initial_lives <= max_lives <= 10}.
     *
     * @param key parameter key
     * @param value new value
     * @throws InvalidParameterValueException if the value breaks the rule
     */
    static void validate(String key, Object value) {
        Map<String, Number> fields = ValueRulesSupport.requireObjectOfNumbers(key, value);
        double initial = ValueRulesSupport.requireField(key, fields, "initial_lives");
        double max = ValueRulesSupport.requireField(key, fields, "max_lives");
        if (initial < 0 || max < 0 || initial > max
                || initial > MAX_ALLOWED_LIVES || max > MAX_ALLOWED_LIVES
                || initial != Math.floor(initial) || max != Math.floor(max)) {
            throw new InvalidParameterValueException(
                    ValueRulesSupport.VALUE_FOR + key + " must satisfy 0 <= initial_lives <= max_lives <= "
                            + MAX_ALLOWED_LIVES + " (integers)");
        }
    }
}
