package ar.edu.utn.frc.tup.p4.administration.services.strategies;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Utility methods to parse and extract values from declarative rules.
 */
public final class StrategyValidationHelper {

    /**
     * Prefix shared by the validation messages that name the parameter.
     */
    public static final String VALUE_FOR = "Value for ";

    /**
     * Shared ObjectMapper instance for converting rules objects into typed Maps.
     */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private StrategyValidationHelper() {
    }

    /**
     * Converts a raw validationRules object to a typed Map.
     *
     * @param rules the raw validationRules object
     * @return a Map representation, or empty map if null
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> asMap(Object rules) {
        if (rules == null) {
            return Collections.emptyMap();
        }
        if (rules instanceof Map<?, ?> rawMap) {
            return (Map<String, Object>) rawMap;
        }
        try {
            return OBJECT_MAPPER.convertValue(rules, new TypeReference<>() { });
        } catch (IllegalArgumentException e) {
            return Collections.emptyMap();
        }
    }

    /**
     * Extracts an optional Long value from the map by key.
     *
     * @param map map of rules
     * @param key key to extract
     * @return Optional containing the Long if present and numeric
     */
    public static Optional<Long> extractLong(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (val == null) {
            return Optional.empty();
        }
        if (val instanceof Number num) {
            return Optional.of(num.longValue());
        }
        try {
            return Optional.of(Long.parseLong(val.toString().trim()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * Extracts an optional Double value from the map by key.
     *
     * @param map map of rules
     * @param key key to extract
     * @return Optional containing the Double if present and numeric
     */
    public static Optional<Double> extractDouble(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (val == null) {
            return Optional.empty();
        }
        if (val instanceof Number num) {
            return Optional.of(num.doubleValue());
        }
        try {
            return Optional.of(Double.parseDouble(val.toString().trim()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * Extracts a list of strings from the map by key.
     *
     * @param map map of rules
     * @param key key to extract
     * @return list of strings, or empty list if absent
     */
    @SuppressWarnings("unchecked")
    public static List<String> extractStringList(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (val == null) {
            return Collections.emptyList();
        }
        if (val instanceof List<?> list) {
            return list.stream().map(Object::toString).toList();
        }
        return Collections.emptyList();
    }
}
