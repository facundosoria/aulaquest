package com.utn.socialnotifications.shared.kafka;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Canonical wire field with the legacy names accepted for it.
 *
 * @param canonical snake_case contract field.
 * @param names canonical first, then accepted aliases.
 */
public record FieldAliases(String canonical, List<String> names) {

    /** Wire names owned by this service must be snake_case. */
    private static final Pattern SNAKE_CASE = Pattern.compile("^[a-z][a-z0-9]*(?:_[a-z0-9]+)*$");

    /**
     * Creates aliases for one contract field. The canonical name wins when present.
     *
     * @param canonicalName snake_case field name.
     * @param aliases accepted non-canonical field names.
     */
    public FieldAliases(final String canonicalName, final String... aliases) {
        this(requireSnakeCase(canonicalName), names(canonicalName, aliases));
    }

    private static String requireSnakeCase(final String canonicalName) {
        if (!SNAKE_CASE.matcher(canonicalName).matches()) {
            throw new IllegalArgumentException("canonical field must be snake_case");
        }
        return canonicalName;
    }

    private static List<String> names(final String canonicalName, final String... aliases) {
        return java.util.stream.Stream.concat(java.util.stream.Stream.of(canonicalName), Arrays.stream(aliases))
                .toList();
    }
}
