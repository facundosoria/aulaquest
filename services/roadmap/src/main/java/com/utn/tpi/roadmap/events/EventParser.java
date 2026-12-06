package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Parsea el texto JSON plano del bus al envelope validado (contratos-kafka v3,
 * §2 y §7). Todo lo malformado — JSON ilegible, campos obligatorios ausentes,
 * {@code eventId} inválido, {@code eventType} fuera del formato canónico,
 * {@code eventVersion} ausente o distinto de 1, timestamp no ISO-8601 con
 * offset — lanza {@link NonRetryableEventException} para que el error handler
 * lo derive a la DLT sin reintentos. Lee el sobre en snake_case
 * ({@code event_id}, {@code event_type}, {@code event_version}): contratos-kafka
 * v8, un solo nombre por campo. Los textos son técnicos en inglés: esta capa es
 * transporte y sus fallos los registra el error handler de Spring Kafka.
 */
@SuppressWarnings("PMD.CommentSize")
public final class EventParser {

    /** Mapper estricto interno: sin String a número ni flotante a entero. */
    private static final ObjectMapper STRICT_MAPPER = strictMapper();

    /** Constructor privado: solo métodos estáticos. */
    private EventParser() {
    }

    /**
     * Envelope ya validado, con el payload como nodo crudo para tiparlo por
     * {@code eventType} en el listener.
     *
     * @param eventId único por evento, para idempotencia
     * @param eventType tipo canónico en SCREAMING_SNAKE_CASE
     * @param timestamp momento UTC del hecho
     * @param producer microservicio emisor
     * @param organizationId organización del evento, nula solo durante compatibilidad legada
     * @param payload cuerpo crudo del evento
     * @param unknownFields campos desconocidos a nivel de envelope
     */
    public record ParsedEnvelope(UUID eventId, String eventType, Instant timestamp, String producer,
            UUID organizationId,
            JsonNode payload, Set<String> unknownFields) {
    }

    /**
     * Parsea y valida un mensaje del bus.
     * @param json texto JSON plano del mensaje
     * @return el envelope validado
     * @throws NonRetryableEventException si el mensaje es malformado o su
     * {@code eventVersion} no es el entero 1
     */
    public static ParsedEnvelope parse(String json) {
        return parse(json, null);
    }

    /**
     * Parses an envelope and validates its optional Kafka organization header.
     * @param json raw event body
     * @param organizationHeader organization Kafka header, when present
     * @return validated envelope
     * @throws NonRetryableEventException for malformed or conflicting organization values
     */
    public static ParsedEnvelope parse(String json, String organizationHeader) {
        if (json == null || json.isBlank()) {
            throw new NonRetryableEventException("Invalid event envelope: empty message");
        }
        RawEnvelope raw = readEnvelope(json);
        validateEnvelope(raw);
        UUID organizationId = resolveOrganization(raw, organizationHeader);
        Set<String> unknown = raw.unknownFields == null ? Set.of() : raw.unknownFields.keySet();
        return new ParsedEnvelope(raw.eventId, raw.eventType, raw.timestamp, raw.producer,
                organizationId, raw.payload, unknown);
    }

    private static RawEnvelope readEnvelope(String json) {
        try {
            return STRICT_MAPPER.readValue(json, RawEnvelope.class);
        } catch (JsonProcessingException ex) {
            throw new NonRetryableEventException("Invalid event envelope: unreadable JSON", ex);
        }
    }

    private static void validateEnvelope(RawEnvelope raw) {
        if (raw.eventId == null) {
            throw new NonRetryableEventException("Invalid event envelope: missing eventId");
        }
        if (raw.eventType == null || raw.eventType.isBlank()
                || !raw.eventType.matches(EventEnvelope.EVENT_TYPE_PATTERN)) {
            throw new NonRetryableEventException("Invalid event envelope: eventType must be SCREAMING_SNAKE_CASE");
        }
        if (raw.eventVersion == null || raw.eventVersion != EventEnvelope.EVENT_VERSION) {
            throw new NonRetryableEventException("Invalid event envelope: eventVersion must be integer 1");
        }
        if (raw.timestamp == null) {
            throw new NonRetryableEventException("Invalid event envelope: missing timestamp");
        }
        if (raw.producer == null || raw.producer.isBlank()) {
            throw new NonRetryableEventException("Invalid event envelope: missing producer");
        }
        if (raw.payload == null || raw.payload.isNull()) {
            throw new NonRetryableEventException("Invalid event envelope: missing payload");
        }
    }

    private static UUID resolveOrganization(RawEnvelope raw, String organizationHeader) {
        UUID headerOrganizationId = parseOrganizationHeader(organizationHeader);
        if (raw.organizationId != null && headerOrganizationId != null
                && !raw.organizationId.equals(headerOrganizationId)) {
            throw new NonRetryableEventException("Invalid event envelope: organization_id header mismatch");
        }
        return raw.organizationId != null ? raw.organizationId : headerOrganizationId;
    }

    private static UUID parseOrganizationHeader(String organizationHeader) {
        if (organizationHeader == null || organizationHeader.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(organizationHeader.trim());
        } catch (IllegalArgumentException exception) {
            throw new NonRetryableEventException("Invalid event envelope: malformed organization_id header", exception);
        }
    }

    /**
     * Mapper estricto para el envelope: {@code "1"} no vale como 1 ni
     * {@code 1.0} como entero (ambos van a DLT).
     * @return mapper configurado
     */
    private static ObjectMapper strictMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
        mapper.coercionConfigFor(LogicalType.Integer)
                .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail);
        return mapper;
    }

    /**
     * Forma cruda del envelope solo para lectura Jackson: refleja los seis
     * campos canónicos en snake_case (contratos-kafka v8), sin Bean Validation
     * (la impone {@link #parse(String)} con errores no reintentables).
     *
     * @param eventId identificador único del evento
     * @param eventType tipo de evento
     * @param eventVersion versión del contrato
     * @param timestamp momento del evento
     * @param producer emisor del evento
     * @param organizationId organización propietaria del evento
     * @param payload cuerpo crudo del evento
     * @param unknownFields campos desconocidos
     */
    record RawEnvelope(
            @JsonProperty("event_id") UUID eventId,
            @JsonProperty("event_type") String eventType,
            @JsonProperty("event_version") Integer eventVersion,
            @JsonProperty("timestamp") @JsonDeserialize(using = StrictTimestampDeserializer.class) Instant timestamp,
            @JsonProperty("producer") String producer,
            @JsonProperty("organization_id") UUID organizationId,
            @JsonProperty("payload") JsonNode payload,
            @JsonAnySetter Map<String, Object> unknownFields) {
    }
}
