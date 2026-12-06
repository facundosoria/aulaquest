package ar.edu.utn.frc.tup.p4.criteria.spec;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Typed access to the generic tree (maps, lists and scalars) a JSON or YAML text is parsed to.
 * Every accessor reports a located problem instead of throwing, and returns null when the value
 * cannot be used.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ReturnEmptyCollectionRatherThanNull"})
final class Tree {

    /** Longest text accepted anywhere in a rubric document. */
    static final int MAX_TEXT = 200;

    private Tree() {
    }

    /**
     * Reads an object whose keys belong to a closed set.
     * @param raw the parsed value
     * @param path path of the value
     * @param allowed the only keys the object may have
     * @param issues where problems are reported
     * @return the object, or null if it is not one
     */
    static Map<String, Object> object(Object raw, String path, Set<String> allowed, Issues issues) {
        if (!(raw instanceof Map<?, ?> map)) {
            issues.error(path, IssueCode.INVALID_TYPE, "Se esperaba un objeto en '" + path + "'");
            return null;
        }
        Map<String, Object> typed = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String key = String.valueOf(entry.getKey());
            String keyPath = join(path, key);
            if (allowed != null && !allowed.contains(key)) {
                issues.error(keyPath, IssueCode.UNKNOWN_FIELD, "El campo '" + key + "' no existe en el esquema",
                        Map.of("allowed", List.copyOf(new TreeSet<>(allowed))));
            } else {
                typed.put(key, entry.getValue());
            }
        }
        return typed;
    }

    /**
     * Reads a whole number inside a range.
     * @param raw the parsed value
     * @param path path of the value
     * @param min lowest accepted value
     * @param max highest accepted value
     * @param issues where problems are reported
     * @return the number, or null if absent or invalid
     */
    static Integer integer(Object raw, String path, int min, int max, Issues issues) {
        if (raw == null) {
            return null;
        }
        BigInteger value = wholeNumber(raw);
        if (value == null) {
            issues.error(path, IssueCode.INVALID_TYPE, "Se esperaba un número entero en '" + path + "'");
            return null;
        }
        if (value.compareTo(BigInteger.valueOf(min)) < 0 || value.compareTo(BigInteger.valueOf(max)) > 0) {
            issues.error(path, IssueCode.OUT_OF_RANGE,
                    "El valor de '" + path + "' debe estar entre " + min + " y " + max,
                    Map.of("min", min, "max", max));
            return null;
        }
        return value.intValue();
    }

    /**
     * Reads a text.
     * @param raw the parsed value
     * @param path path of the value
     * @param issues where problems are reported
     * @return the text, or null if absent or invalid
     */
    static String text(Object raw, String path, Issues issues) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String value)) {
            issues.error(path, IssueCode.INVALID_TYPE, "Se esperaba un texto en '" + path + "'");
            return null;
        }
        if (value.length() > MAX_TEXT) {
            issues.error(path, IssueCode.OUT_OF_RANGE, "El texto de '" + path + "' supera " + MAX_TEXT
                    + " caracteres", Map.of("max", MAX_TEXT));
            return null;
        }
        return value;
    }

    /**
     * Reads a list.
     * @param raw the parsed value
     * @param path path of the value
     * @param issues where problems are reported
     * @return the list, or null if absent or not a list
     */
    static List<?> list(Object raw, String path, Issues issues) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof List<?> value)) {
            issues.error(path, IssueCode.INVALID_TYPE, "Se esperaba una lista en '" + path + "'");
            return null;
        }
        return value;
    }

    /**
     * Joins a parent path and a key.
     * @param parent path of the parent, empty for the root
     * @param key the key
     * @return the path of the key
     */
    static String join(String parent, String key) {
        return parent.isEmpty() ? key : parent + "." + key;
    }

    /**
     * Whole number held by a parsed scalar.
     * @param raw the parsed value
     * @return the number, or null if the value is not a whole number
     */
    static BigInteger wholeNumber(Object raw) {
        if (raw instanceof Integer || raw instanceof Long || raw instanceof Short || raw instanceof Byte) {
            return BigInteger.valueOf(((Number) raw).longValue());
        }
        if (raw instanceof BigInteger big) {
            return big;
        }
        if (raw instanceof Double || raw instanceof Float || raw instanceof BigDecimal) {
            // .nan y .inf son escalares YAML válidos que no tienen representación decimal
            if (raw instanceof Number number && (Double.isNaN(number.doubleValue())
                    || Double.isInfinite(number.doubleValue())) && !(raw instanceof BigDecimal)) {
                return null;
            }
            BigDecimal decimal = new BigDecimal(raw.toString());
            return decimal.stripTrailingZeros().scale() <= 0 ? decimal.toBigIntegerExact() : null;
        }
        return null;
    }
}
