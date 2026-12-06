package com.utn.socialnotifications.common.web;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import jakarta.validation.ConstraintViolation;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.validation.FieldError;

/**
 * Builds the {@code errors[]} entries of a validation problem: {@code {field, code, params}}, one per
 * invalid field. The value the user sent is never echoed back.
 */
public final class FieldErrors {

    /** Constraints that mean "missing". */
    private static final Set<String> REQUIRED = Set.of("NotNull", "NotBlank", "NotEmpty");

    /** Constraints that bound a length. */
    private static final Set<String> LENGTH = Set.of("Size", "Length");

    /** Constraints that bound a number or a date. */
    private static final Set<String> RANGE = Set.of("Min", "Max", "DecimalMin", "DecimalMax", "Positive",
            "PositiveOrZero", "Negative", "NegativeOrZero", "Range", "Past", "PastOrPresent", "Future",
            "FutureOrPresent");

    /** Constraints that check a format. */
    private static final Set<String> FORMAT = Set.of("Pattern", "Email", "typeMismatch");

    /** Java property segments inside a binding path such as {@code items[0].firstName}. */
    private static final Pattern SEGMENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    /** Same naming the application uses for JSON bodies. */
    private static final PropertyNamingStrategies.SnakeCaseStrategy SNAKE =
            new PropertyNamingStrategies.SnakeCaseStrategy();

    private FieldErrors() {
        // Static helpers only.
    }

    /**
     * Builds one entry.
     *
     * @param field field name as it travels on the wire.
     * @param code field code.
     * @param params variable data with camelCase keys, may be {@code null}.
     * @return the entry.
     */
    public static Map<String, Object> entry(final String field, final NotificationsErrorCode code,
                                            final Map<String, Object> params) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("field", field);
        entry.put("code", code.name());
        entry.put("params", params == null ? Map.of() : params);
        return entry;
    }

    /**
     * Builds one entry without params.
     *
     * @param field field name as it travels on the wire.
     * @param code field code.
     * @return the entry.
     */
    public static Map<String, Object> entry(final String field, final NotificationsErrorCode code) {
        return entry(field, code, Map.of());
    }

    /**
     * Converts Spring binding errors.
     *
     * @param errors field errors.
     * @param jsonBody {@code true} when the fields come from a JSON body, so their names are written in
     *                 snake_case like the body; {@code false} for query parameters, which keep their name.
     * @return the entries.
     */
    public static List<Map<String, Object>> from(final List<FieldError> errors, final boolean jsonBody) {
        return errors.stream()
                .map(error -> {
                    Map<String, Object> params = paramsOf(error);
                    return entry(jsonBody ? wireName(error.getField()) : error.getField(), codeFor(error, params),
                            params);
                })
                .toList();
    }

    private static NotificationsErrorCode codeFor(final FieldError error, final Map<String, Object> params) {
        NotificationsErrorCode code = codeOf(error.getCode());
        if (code == NotificationsErrorCode.VALIDATION_TOO_LONG && params.get("min") instanceof Number min
                && sizeOf(error.getRejectedValue()) < min.longValue()) {
            return NotificationsErrorCode.VALIDATION_TOO_SHORT;
        }
        return code;
    }

    private static long sizeOf(final Object value) {
        if (value instanceof CharSequence text) {
            return text.length();
        }
        if (value instanceof java.util.Collection<?> collection) {
            return collection.size();
        }
        if (value instanceof Map<?, ?> map) {
            return map.size();
        }
        return Long.MAX_VALUE;
    }

    /**
     * Maps a Bean Validation constraint name to a field code.
     *
     * @param constraint constraint simple name ({@code NotBlank}, {@code Size}...), may be {@code null}.
     * @return the field code.
     */
    public static NotificationsErrorCode codeOf(final String constraint) {
        if (constraint == null) {
            return NotificationsErrorCode.VALIDATION_INVALID_VALUE;
        }
        if (REQUIRED.contains(constraint)) {
            return NotificationsErrorCode.VALIDATION_REQUIRED;
        }
        if (LENGTH.contains(constraint)) {
            return NotificationsErrorCode.VALIDATION_TOO_LONG;
        }
        if (RANGE.contains(constraint)) {
            return NotificationsErrorCode.VALIDATION_OUT_OF_RANGE;
        }
        if (FORMAT.contains(constraint)) {
            return NotificationsErrorCode.VALIDATION_INVALID_FORMAT;
        }
        return NotificationsErrorCode.VALIDATION_INVALID_VALUE;
    }

    /**
     * Converts a Java property path to its snake_case JSON name.
     *
     * @param path property path, for example {@code items[0].firstName}.
     * @return JSON path, for example {@code items[0].first_name}.
     */
    public static String wireName(final String path) {
        Matcher matcher = SEGMENT.matcher(path);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(out, Matcher.quoteReplacement(SNAKE.translate(matcher.group())));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static Map<String, Object> paramsOf(final FieldError error) {
        if (!error.contains(ConstraintViolation.class)) {
            return Map.of();
        }
        Map<String, Object> attributes = error.unwrap(ConstraintViolation.class)
                .getConstraintDescriptor().getAttributes();
        Map<String, Object> params = new LinkedHashMap<>();
        copyBound(attributes, "min", params);
        copyBound(attributes, "max", params);
        copyBound(attributes, "value", params);
        if (params.containsKey("value")) {
            Object value = params.remove("value");
            params.put("Min".equals(error.getCode()) || "DecimalMin".equals(error.getCode()) ? "min" : "max",
                    value);
        }
        if (LENGTH.contains(error.getCode()) && Integer.valueOf(Integer.MAX_VALUE).equals(params.get("max"))) {
            params.remove("max");
        }
        if (LENGTH.contains(error.getCode()) && Integer.valueOf(0).equals(params.get("min"))) {
            params.remove("min");
        }
        return params;
    }

    private static void copyBound(final Map<String, Object> attributes, final String name,
                                  final Map<String, Object> params) {
        Object value = attributes.get(name);
        if (value instanceof Number || value instanceof CharSequence) {
            params.put(name, value);
        }
    }
}
