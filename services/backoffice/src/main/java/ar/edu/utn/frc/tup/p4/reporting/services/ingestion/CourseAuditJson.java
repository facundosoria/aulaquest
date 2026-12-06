package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.UUID;

/** Strict JSON field readers shared by the course audit parser. */
final class CourseAuditJson {

    /** Separator of the snake_case wire names. */
    private static final char UNDERSCORE = '_';

    private CourseAuditJson() {
    }

    /** Validates UUIDs strictly, rejecting shortened UUID.fromString inputs.
     * @param node containing object
     * @param name snake_case field name
     * @param required whether absence is invalid
     * @return canonical UUID, or null for an absent optional field
     */
    static UUID uuid(JsonNode node, String name, boolean required) {
        String value = text(node, name, required);
        if (value == null) {
            return null;
        }
        try {
            UUID parsed = UUID.fromString(value);
            if (parsed.toString().equalsIgnoreCase(value)) {
                return parsed;
            }
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(name + " must be a UUID", exception);
        }
        throw new IllegalArgumentException(name + " must be a canonical UUID");
    }

    /** Reads text without coercion or treating a blank value as absence.
     * @param node containing object
     * @param name snake_case field name
     * @param required whether absence is invalid
     * @return reported nonblank text, or null for an absent optional field
     */
    static String text(JsonNode node, String name, boolean required) {
        JsonNode value = field(node, name);
        if (value == null || value.isNull()) {
            if (required) {
                throw new IllegalArgumentException(name + " is required");
            }
            return null;
        }
        if (!value.isTextual() || value.textValue().isBlank()) {
            throw new IllegalArgumentException(name + " must be nonblank text");
        }
        return value.textValue();
    }

    /**
     * Prefers the wire name, accepting a legacy camelCase name if absent.
     * @param node containing object
     * @param name snake_case field name
     * @return field node, or null when absent
     */
    static JsonNode field(JsonNode node, String name) {
        JsonNode value = node.get(name);
        if (value != null) {
            return value;
        }
        StringBuilder legacy = new StringBuilder();
        boolean uppercase = false;
        for (char character : name.toCharArray()) {
            if (character == UNDERSCORE) {
                uppercase = true;
            } else {
                legacy.append(uppercase ? Character.toUpperCase(character) : character);
                uppercase = false;
            }
        }
        return node.get(legacy.toString());
    }

    /**
     * Rejects missing and non-object structures with a field-only reason.
     * @param node candidate object
     * @param name structural field name
     */
    static void requireObject(JsonNode node, String name) {
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException(name + " must be an object");
        }
    }
}
