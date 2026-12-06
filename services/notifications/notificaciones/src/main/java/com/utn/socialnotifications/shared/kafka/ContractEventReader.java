package com.utn.socialnotifications.shared.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Reads the contractual part of a Kafka event and drops everything else. */
@Component
public final class ContractEventReader {

    /** Milliseconds in one second. */
    private static final long MILLIS_PER_SECOND = 1000L;

    /** Contract envelope event identifier field. */
    public static final FieldAliases EVENT_ID = new FieldAliases("event_id", "eventId", "UUID");

    /** Contract envelope event type field. */
    public static final FieldAliases EVENT_TYPE = new FieldAliases("event_type", "eventType", "type");

    /** Contract envelope event version field. */
    public static final FieldAliases EVENT_VERSION = new FieldAliases("event_version", "eventVersion", "version");

    /** Contract envelope timestamp field. */
    public static final FieldAliases TIMESTAMP = new FieldAliases("timestamp");

    /** Contract envelope producer field. */
    public static final FieldAliases PRODUCER = new FieldAliases("producer");

    /** Optional organization field on organization-aware event envelopes. */
    public static final FieldAliases ORGANIZATION_ID = new FieldAliases("organization_id", "organizationId");

    /** Contract envelope payload field. */
    public static final FieldAliases PAYLOAD = new FieldAliases("payload");

    /** JSON parser. */
    private final ObjectMapper objectMapper;

    /**
     * Creates the reader.
     *
     * @param mapper JSON parser.
     */
    public ContractEventReader(final ObjectMapper mapper) {
        this.objectMapper = mapper;
    }

    /**
     * Reads a raw JSON event.
     *
     * @param raw raw Kafka value.
     * @return normalized envelope.
     * @throws JsonProcessingException when the value is not JSON.
     */
    public ContractEnvelope read(final String raw) throws JsonProcessingException {
        JsonNode root = objectMapper.readTree(raw);
        return new ContractEnvelope(
                uuid(root, EVENT_ID),
                text(root, EVENT_TYPE),
                integer(root, EVENT_VERSION),
                instant(root, TIMESTAMP),
                text(root, PRODUCER),
                uuid(root, ORGANIZATION_ID),
                new ContractPayload(node(root, PAYLOAD)));
    }

    private static JsonNode node(final JsonNode root, final FieldAliases aliases) {
        if (root == null || !root.isObject()) {
            return null;
        }
        for (String name : aliases.names()) {
            JsonNode found = root.get(name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static String text(final JsonNode root, final FieldAliases aliases) {
        JsonNode found = node(root, aliases);
        return found == null || found.isNull() ? null : found.asText();
    }

    private static UUID uuid(final JsonNode root, final FieldAliases aliases) {
        String value = text(root, aliases);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static Integer integer(final JsonNode root, final FieldAliases aliases) {
        JsonNode found = node(root, aliases);
        if (found == null || found.isNull()) {
            return null;
        }
        if (found.isInt()) {
            return found.intValue();
        }
        if (found.isTextual()) {
            try {
                return Integer.valueOf(found.asText());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    private static Instant instant(final JsonNode root, final FieldAliases aliases) {
        JsonNode found = node(root, aliases);
        if (found != null && found.isNumber()) {
            BigDecimal millis = found.decimalValue().multiply(BigDecimal.valueOf(MILLIS_PER_SECOND));
            return Instant.ofEpochMilli(millis.setScale(0, RoundingMode.DOWN).longValue());
        }
        String value = found == null || found.isNull() ? null : found.asText();
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }
}
