package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;

import java.util.Map;

/** Rule of the PAR-03 coins and the PAR-07 prices, read by T09 (Mercado). */
final class CatalogAmountRules {

    /** Constants and static rules only: it must not be instantiated. */
    private CatalogAmountRules() {
    }

    /**
     * Requires a non-empty object whose fields are whole numbers between 0 and
     * the Java int limit, the same guarantee PAR-12 gives for its lives.
     *
     * @param key parameter key
     * @param value new value
     * @throws InvalidParameterValueException if the value breaks the rule
     */
    static void validate(String key, Object value) {
        Map<String, Number> fields = ValueRulesSupport.requireObjectOfNumbers(key, value);
        for (Number field : fields.values()) {
            double amount = field.doubleValue();
            if (amount < 0 || amount > Integer.MAX_VALUE || amount != Math.floor(amount)) {
                throw new InvalidParameterValueException(ValueRulesSupport.VALUE_FOR + key
                        + " must hold integer fields between 0 and " + Integer.MAX_VALUE);
            }
        }
    }
}
