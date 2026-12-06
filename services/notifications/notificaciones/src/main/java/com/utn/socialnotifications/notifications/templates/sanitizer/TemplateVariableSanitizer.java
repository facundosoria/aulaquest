package com.utn.socialnotifications.notifications.templates.sanitizer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Sanitizes template variable values to neutralize injection attacks.
 */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class TemplateVariableSanitizer {

    /**
     * Pattern for dangerous pseudoprotocols.
     */
    private static final Pattern DANGEROUS_SCHEME_PATTERN =
            Pattern.compile("(?i)\\b(javascript|vbscript|data\\s*:\\s*text\\/html)\\s*:", Pattern.CASE_INSENSITIVE);

    /**
     * Extra buffer capacity for HTML entity expansion.
     */
    private static final int BUFFER_EXTRA_CAPACITY = 16;

    /**
     * Sanitizes a single variable string value.
     *
     * @param input raw variable value from payload.
     * @return safe sanitized string, or null if input was null.
     */
    public String sanitize(final String input) {
        if (input == null) {
            return null;
        }

        if (input.isEmpty()) {
            return "";
        }

        String escaped = escapeHtmlAndStripControls(input);
        Matcher schemeMatcher = DANGEROUS_SCHEME_PATTERN.matcher(escaped);
        if (schemeMatcher.find()) {
            escaped = schemeMatcher.replaceAll("$1&#58;");
        }

        return escaped;
    }

    /**
     * Sanitizes all String values in a payload variables map.
     *
     * @param payload map of payload variables.
     * @return map with sanitized variables, never null.
     */
    public Map<String, Object> sanitizePayload(final Map<String, Object> payload) {
        if (payload == null) {
            return Collections.emptyMap();
        }

        Map<String, Object> sanitized = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : payload.entrySet()) {
            sanitized.put(entry.getKey(), sanitizeObject(entry.getValue()));
        }
        return Collections.unmodifiableMap(sanitized);
    }

    /**
     * Checks if input contains dangerous characters or script patterns.
     *
     * @param input input string to inspect.
     * @return true if input has no dangerous characters, false otherwise.
     */
    public boolean isSafe(final String input) {
        if (input == null || input.isEmpty()) {
            return true;
        }
        return !containsUnsafeCharacters(input)
                && !DANGEROUS_SCHEME_PATTERN.matcher(input).find();
    }

    /**
     * Sanitizes an arbitrary object value.
     *
     * @param value object to sanitize.
     * @return sanitized object.
     */
    @SuppressWarnings("unchecked")
    private Object sanitizeObject(final Object value) {
        if (value instanceof String stringValue) {
            return sanitize(stringValue);
        }
        if (value instanceof Map<?, ?> mapValue) {
            return sanitizePayload((Map<String, Object>) mapValue);
        }
        if (value instanceof List<?> listValue) {
            List<Object> sanitizedList = new ArrayList<>(listValue.size());
            for (Object item : listValue) {
                sanitizedList.add(sanitizeObject(item));
            }
            return Collections.unmodifiableList(sanitizedList);
        }
        return value;
    }

    /**
     * Determines whether text contains characters requiring escaping or stripping.
     *
     * @param text text to inspect.
     * @return true if sanitizing is required, false otherwise.
     */
    private boolean containsUnsafeCharacters(final String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isHtmlSpecial(c) || isStrippedControl(c)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Escapes HTML and strips unsafe invisible/control chars in one pass.
     *
     * @param text text to escape.
     * @return escaped text.
     */
    private String escapeHtmlAndStripControls(final String text) {
        if (!containsUnsafeCharacters(text)) {
            return text;
        }
        StringBuilder sb = new StringBuilder(text.length() + BUFFER_EXTRA_CAPACITY);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isStrippedControl(c)) {
                continue;
            }
            switch (c) {
                case '&':
                    sb.append("&amp;");
                    break;
                case '<':
                    sb.append("&lt;");
                    break;
                case '>':
                    sb.append("&gt;");
                    break;
                case '"':
                    sb.append("&quot;");
                    break;
                case '\'':
                    sb.append("&#39;");
                    break;
                default:
                    sb.append(c);
                    break;
            }
        }
        return sb.toString();
    }

    /**
     * Determines if a character must be escaped as HTML.
     *
     * @param c character to inspect.
     * @return true if the character is HTML-special.
     */
    private boolean isHtmlSpecial(final char c) {
        return c == '<' || c == '>' || c == '&' || c == '"' || c == '\'';
    }

    /**
     * Determines if a character must be removed from template variables.
     *
     * @param c character to inspect.
     * @return true if the character is unsafe invisible/control text.
     */
    private boolean isStrippedControl(final char c) {
        return c <= '\u001F' && c != '\n' && c != '\t'
                || c == '\u007F'
                || c >= '\u200B' && c <= '\u200D'
                || c == '\uFEFF'
                || c >= '\u202A' && c <= '\u202E'
                || c >= '\u2066' && c <= '\u2069';
    }
}
