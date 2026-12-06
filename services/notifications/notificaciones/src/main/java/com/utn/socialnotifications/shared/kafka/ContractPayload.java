package com.utn.socialnotifications.shared.kafka;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** Payload reader that exposes only explicit contract fields and aliases. */
public final class ContractPayload {

    /** Raw payload node. */
    private final JsonNode payload;

    /**
     * Creates a payload reader.
     *
     * @param node raw payload node.
     */
    public ContractPayload(final JsonNode node) {
        this.payload = node;
    }

    /**
     * Raw node of the first matching contract field.
     *
     * @param aliases accepted names, canonical first.
     * @return field node, or null.
     */
    public JsonNode node(final FieldAliases aliases) {
        if (payload == null || !payload.isObject() || aliases == null) {
            return null;
        }
        for (String name : aliases.names()) {
            JsonNode found = payload.get(name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * Reads a text field.
     *
     * @param aliases accepted names.
     * @return text value, or null.
     */
    public String text(final FieldAliases aliases) {
        JsonNode found = node(aliases);
        return found == null || found.isNull() ? null : found.asText();
    }

    /**
     * Reads a UUID field.
     *
     * @param aliases accepted names.
     * @return parsed UUID, or null.
     */
    public UUID uuid(final FieldAliases aliases) {
        String value = text(aliases);
        if (value == null || value.isBlank()) {
            return null;
        }
        return parseUuid(value);
    }

    /**
     * Reads an array of UUIDs.
     *
     * @param aliases accepted names.
     * @return valid UUIDs only.
     */
    public Set<UUID> uuidSet(final FieldAliases aliases) {
        JsonNode found = node(aliases);
        Set<UUID> values = new LinkedHashSet<>();
        if (found == null || !found.isArray()) {
            return values;
        }
        found.forEach(item -> {
            UUID parsed = parseUuid(item.asText());
            if (parsed != null) {
                values.add(parsed);
            }
        });
        return values;
    }

    /**
     * Reads an ISO-8601 instant.
     *
     * @param aliases accepted names.
     * @return parsed instant, or null.
     */
    public Instant instant(final FieldAliases aliases) {
        String value = text(aliases);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static UUID parseUuid(final String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
