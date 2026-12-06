package ar.edu.utn.frc.tup.p4.mappers;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Translates the keys of JSON documents persisted in camelCase to the snake_case
 * HTTP wire names and back, recursively. Stored rows keep their camelCase keys,
 * so the documents need no migration.
 */
public final class WireKeys {

    /** Word boundary inside a camelCase key. */
    private static final Pattern CAMEL_BOUNDARY = Pattern.compile("([a-z0-9])([A-Z])");

    /** Word boundary inside a snake_case key. */
    private static final Pattern SNAKE_BOUNDARY = Pattern.compile("_([a-z0-9])");

    private WireKeys() {
        // Pure key translation functions.
    }

    /**
     * Renames stored camelCase keys to snake_case wire names, recursively.
     * @param document persisted document
     * @return the same document keyed by wire names
     */
    public static Map<String, Object> toWire(Map<String, ?> document) {
        return renameKeys(document, key -> CAMEL_BOUNDARY.matcher(key).replaceAll("$1_$2").toLowerCase(Locale.ROOT));
    }

    /**
     * Renames snake_case wire keys back to stored camelCase keys, recursively.
     * When both spellings of a key are present, the snake_case one wins:
     * it is the one written through the HTTP API.
     * @param wire document keyed by wire names
     * @return the same document keyed by stored names
     */
    public static Map<String, Object> toDocument(Map<String, ?> wire) {
        return renameKeys(wire, key -> SNAKE_BOUNDARY.matcher(key)
                .replaceAll(match -> match.group(1).toUpperCase(Locale.ROOT)));
    }

    private static Map<String, Object> renameKeys(Map<String, ?> source, UnaryOperator<String> rename) {
        Map<String, Object> renamed = new LinkedHashMap<>();
        Map<String, Object> translated = new LinkedHashMap<>();
        for (Map.Entry<String, ?> field : source.entrySet()) {
            String key = String.valueOf(field.getKey());
            String target = rename.apply(key);
            Object value = field.getValue() instanceof Map<?, ?> nested ? renameKeys(stringKeys(nested), rename)
                    : field.getValue();
            (target.equals(key) ? renamed : translated).put(target, value);
        }
        renamed.putAll(translated);
        return renamed;
    }

    private static Map<String, Object> stringKeys(Map<?, ?> nested) {
        Map<String, Object> copy = new LinkedHashMap<>();
        nested.forEach((key, value) -> copy.put(String.valueOf(key), value));
        return copy;
    }
}
