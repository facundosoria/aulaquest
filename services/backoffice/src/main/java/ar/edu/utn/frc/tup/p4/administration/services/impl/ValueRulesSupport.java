package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shared helpers of the global parameter value rules (US-01 CA4).
 */
final class ValueRulesSupport {

    /** Common prefix of the value error messages. */
    static final String VALUE_FOR = "Value for ";

    /** Common prefix of the level curve error messages. */
    static final String LEVEL_CURVE = "Level curve (";

    /** Upper bound of a percentage. */
    static final int MAX_PERCENTAGE = 100;

    /** Lowest whole BigDecimal that is written as a long. */
    private static final BigDecimal MIN_LONG = BigDecimal.valueOf(Long.MIN_VALUE);

    /** Highest whole BigDecimal that is written as a long. */
    private static final BigDecimal MAX_LONG = BigDecimal.valueOf(Long.MAX_VALUE);

    /** Constants and static helpers only: it must not be instantiated. */
    private ValueRulesSupport() {
    }

    /**
     * Requires a non-empty object whose fields are all numeric.
     *
     * @param key parameter key
     * @param value new value
     * @return the fields as numbers
     */
    static Map<String, Number> requireObjectOfNumbers(String key, Object value) {
        if (!(value instanceof Map<?, ?> map) || map.isEmpty()) {
            throw new InvalidParameterValueException(
                    "Value format for " + key + " must be a non-empty JSON object");
        }
        Map<String, Number> numbers = new HashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String field)) {
                throw new InvalidParameterValueException("Value keys for " + key + " must be strings");
            }
            if (!(entry.getValue() instanceof Number number)) {
                throw new InvalidParameterValueException("Value fields for " + key + " must be numeric");
            }
            numbers.put(field, number);
        }
        return numbers;
    }

    /**
     * Reads a required numeric field of a parameter object.
     *
     * @param key parameter key
     * @param fields numeric fields of the value
     * @param field field name
     * @return the numeric value
     */
    static double requireField(String key, Map<String, Number> fields, String field) {
        Number number = fields.get(field);
        if (number == null) {
            throw new InvalidParameterValueException("Value for " + key + " is missing field '" + field + "'");
        }
        return number.doubleValue();
    }

    /**
     * Writes whole decimals (300.0) as integers (300) at any depth. Text ("3")
     * and real decimals (2.5) are kept so validate() rejects them (V33 converts
     * numeric text, but only once over the stored rows).
     *
     * @param value a number, or a map or list that holds numbers
     * @return the same structure with whole decimals written as integers
     */
    static Object wholeNumbersAsLong(Object value) {
        if (value instanceof Number number) {
            return isWholeDecimal(number) ? (Object) number.longValue() : number;
        }
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> converted = new LinkedHashMap<>();
            map.forEach((key, entry) -> converted.put(key, wholeNumbersAsLong(entry)));
            return converted;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(ValueRulesSupport::wholeNumbersAsLong).toList();
        }
        return value;
    }

    /**
     * Tells whether a decimal type holds a whole number that fits in a long.
     * A BigDecimal is checked exactly, without going through a double.
     *
     * @param number the number to check
     * @return true for a Double, Float or BigDecimal with no decimals
     */
    private static boolean isWholeDecimal(Number number) {
        if (number instanceof BigDecimal decimal) {
            return decimal.stripTrailingZeros().scale() <= 0
                    && decimal.compareTo(MIN_LONG) >= 0 && decimal.compareTo(MAX_LONG) <= 0;
        }
        if (!(number instanceof Double || number instanceof Float)) {
            return false;
        }
        double amount = number.doubleValue();
        return amount == Math.rint(amount) && Math.abs(amount) < Long.MAX_VALUE;
    }
}
