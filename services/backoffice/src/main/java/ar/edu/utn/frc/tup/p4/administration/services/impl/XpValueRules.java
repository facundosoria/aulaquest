package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;

import java.util.Map;

/** Checks shared by the structured parameters that carry XP values. */
final class XpValueRules {

    /** Constants and static rules only: it must not be instantiated. */
    private XpValueRules() {
    }

    /**
     * Requires a whole XP value between 0 and the given limit.
     *
     * @param key parameter key
     * @param value the XP as sent
     * @param max highest accepted XP
     * @return the XP as a long
     */
    static long requireWholeXp(String key, Object value, long max) {
        if (!(value instanceof Number number)) {
            throw new InvalidParameterValueException("Value fields for " + key + " must be numeric");
        }
        double amount = number.doubleValue();
        if (amount != Math.floor(amount) || amount < 0 || amount > max) {
            throw new BusinessRuleViolationException(
                    "XP values for " + key + " must be whole numbers between 0 and " + max);
        }
        return number.longValue();
    }

    /**
     * Requires a map that is not empty.
     *
     * @param key parameter key
     * @param value new value
     * @return the map
     */
    static Map<?, ?> requireNonEmptyMap(String key, Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new InvalidParameterValueException(
                    "Value format for " + key + " must be a valid JSON object or map");
        }
        if (map.isEmpty()) {
            throw new InvalidParameterValueException("Value structure for " + key + " cannot be empty");
        }
        return map;
    }
}
