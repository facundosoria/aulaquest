package com.utn.socialnotifications.notifications.templates.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Business-rule checks shared by {@link NotificationTemplate} (G02-T01,
 * BR-01..BR-07)
 * and the template syntax validator (G02-T03).
 */
final class TemplateInvariants {

    /** Maximum allowed length of the title template (BR-03). */
    static final int MAX_TITLE_LENGTH = 120;

    /** Maximum allowed length of the body template (BR-03). */
    static final int MAX_BODY_LENGTH = 500;

    /** Number assigned to the first version of a template. */
    static final int INITIAL_VERSION = 1;

    /** Allowed characters for a template identifier. */
    private static final Pattern TEMPLATE_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_]+$");

    /** Utility class. */
    private TemplateInvariants() {
    }


    /**
     * Validates that a string is neither null nor blank.
     *
     * @param value value to check.
     * @param fieldName field name for the error message.
     * @return the same value when valid.
     */
    static String requireNotBlank(final String value, final String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value;
    }

    /**
     * Validates the template identifier (BR-01).
     *
     * @param value candidate identifier.
     * @return the same identifier when valid.
     */
    static String requireTemplateId(final String value) {
        String id = requireNotBlank(value, "templateId");
        if (!TEMPLATE_ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("templateId must be alphanumeric (letters, digits or underscores)");
        }
        return id;
    }

    /**
     * Validates the title template (BR-03).
     *
     * @param value candidate title.
     * @return the same title when valid.
     */
    static String requireTitle(final String value) {
        String title = requireNotBlank(value, "titleTemplate");
        if (title.length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException(
                    "titleTemplate must not exceed " + MAX_TITLE_LENGTH + " characters");
        }
        return title;
    }

    /**
     * Validates the body template (BR-03).
     *
     * @param value candidate body.
     * @return the same body when valid.
     */
    static String requireBody(final String value) {
        String body = requireNotBlank(value, "bodyTemplate");
        if (body.length() > MAX_BODY_LENGTH) {
            throw new IllegalArgumentException("bodyTemplate must not exceed " + MAX_BODY_LENGTH + " characters");
        }
        return body;
    }

    /**
     * Validates the version number.
     *
     * @param value candidate version.
     * @return the same version when valid.
     */
    static int requireVersion(final int value) {
        if (value < INITIAL_VERSION) {
            throw new IllegalArgumentException("version must be at least " + INITIAL_VERSION);
        }
        return value;
    }

    /**
     * Validates and copies the required variables (BR-07: snake_case, unique).
     *
     * @param variables candidate names; null means none.
     * @return unmodifiable list preserving order.
     */
    static List<String> normalizeRequiredVariables(final List<String> variables) {
        if (variables == null) {
            return List.of();
        }
        List<String> normalized = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String variable : variables) {
            String name = requireNotBlank(variable, "required variable");
            requireSnakeCase(name, "required variable");
            if (!seen.add(name)) {
                throw new IllegalArgumentException("Variable name must not be repeated within the same template");
            }
            normalized.add(name);
        }
        return Collections.unmodifiableList(normalized);
    }

    /**
     * Validates and copies the fallback values (BR-07 keys, non-null values).
     *
     * @param fallbacks candidate map; null means none.
     * @return unmodifiable map preserving order.
     */
    static Map<String, String> normalizeFallbackValues(final Map<String, String> fallbacks) {
        if (fallbacks == null) {
            return Map.of();
        }
        Map<String, String> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : fallbacks.entrySet()) {
            String name = requireNotBlank(entry.getKey(), "fallback variable");
            requireSnakeCase(name, "fallback variable");
            String fallbackValue = Objects.requireNonNull(entry.getValue(),
                    "fallback value must not be null for " + name);
            normalized.put(name, fallbackValue);
        }
        return Collections.unmodifiableMap(normalized);
    }

    /**
     * Validates the variable types (G02-T06): each typed variable is declared.
     *
     * @param types candidate map; null means all variables are STRING.
     * @param required required variable names.
     * @param fallbacks fallback values by variable name.
     * @return unmodifiable map preserving order.
     */
    static Map<String, VariableType> normalizeVariableTypes(final Map<String, VariableType> types,
                                                                    final List<String> required,
                                                                    final Map<String, String> fallbacks) {
        if (types == null) {
            return Map.of();
        }
        Map<String, VariableType> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, VariableType> entry : types.entrySet()) {
            String name = requireNotBlank(entry.getKey(), "typed variable");
            if (!required.contains(name) && !fallbacks.containsKey(name)) {
                throw new IllegalArgumentException(
                        "Variable " + name + " has a type but is not declared as required or fallback");
            }
            VariableType type = Objects.requireNonNull(entry.getValue(), "variable type must not be null for " + name);
            normalized.put(name, type);
        }
        return Collections.unmodifiableMap(normalized);
    }

    /**
     * Validates that a variable name follows snake_case (BR-07).
     *
     * @param name variable name.
     * @param label label for the error message.
     */
    static void requireSnakeCase(final String name, final String label) {
        if (!NotificationTemplate.VARIABLE_NAME_PATTERN.matcher(name).matches()) {
            throw new IllegalArgumentException(label + " " + name + " must follow snake_case");
        }
    }

}
