package ar.edu.utn.frc.tup.p4.llm.score;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

/** Shared primitives for the external Kafka evaluator contract. */
public final class LlmEventFields {
    /** Utility class. */
    private LlmEventFields() {
        // Static validation primitives only.
    }

    /**
     * Reads required nonblank text.
     * @param node containing object
     * @param field contractual field name
     * @return unchanged text
     */
    public static String requiredText(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new InvalidLlmEventException(field + " is required");
        }
        return value.asText();
    }

    /**
     * Reads a UUID without substituting a missing identity.
     * @param node containing object
     * @param field contractual field name
     * @return validated UUID
     */
    public static UUID requiredUuid(JsonNode node, String field) {
        try {
            return UUID.fromString(requiredText(node, field));
        } catch (IllegalArgumentException invalid) {
            throw new InvalidLlmEventException(field + " must be a UUID", invalid);
        }
    }

    /**
     * Reads an ISO-8601 UTC timestamp ending in Z.
     * @param node containing object
     * @param field contractual field name
     * @return validated instant
     */
    public static Instant requiredUtcInstant(JsonNode node, String field) {
        String value = requiredText(node, field);
        if (!value.endsWith("Z")) {
            throw new InvalidLlmEventException(field + " must be an ISO-8601 UTC instant");
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException invalid) {
            throw new InvalidLlmEventException(field + " must be an ISO-8601 UTC instant", invalid);
        }
    }
}
