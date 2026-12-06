package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;

import java.util.Map;

/** Rule of the PAR-14 Golden Set tolerance (Skill Hub). */
final class Par14ToleranceRules {

    /** Constants and static rules only: it must not be instantiated. */
    private Par14ToleranceRules() {
    }

    /**
     * Requires numeric {@code average} and {@code dimension} with
     * {@code 0 < average <= dimension <= 100}.
     *
     * @param key parameter key
     * @param value new value
     * @throws InvalidParameterValueException if the value breaks the rule
     */
    static void validate(String key, Object value) {
        Map<String, Number> fields = ValueRulesSupport.requireObjectOfNumbers(key, value);
        double average = ValueRulesSupport.requireField(key, fields, "average");
        double dimension = ValueRulesSupport.requireField(key, fields, "dimension");
        if (average <= 0 || average > ValueRulesSupport.MAX_PERCENTAGE
                || dimension <= 0 || dimension > ValueRulesSupport.MAX_PERCENTAGE
                || average > dimension) {
            throw new InvalidParameterValueException(
                    ValueRulesSupport.VALUE_FOR + key
                            + " must satisfy 0 < average <= dimension <= " + ValueRulesSupport.MAX_PERCENTAGE);
        }
    }
}
