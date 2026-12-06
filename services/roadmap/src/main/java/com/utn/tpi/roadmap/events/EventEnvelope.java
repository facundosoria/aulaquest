package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Envelope del contrato del bus (contratos-kafka v8, §2): los seis campos
 * obligatorios y payload tipado, con {@code eventVersion} entero igual a
 * {@code 1}. Escribe y lee snake_case ({@code event_id}, {@code event_type},
 * {@code event_version}): un solo nombre por campo, sin alias. Valida
 * timestamps con {@link StrictTimestampDeserializer}. La validez de
 * {@code eventVersion} la impone {@code EventParser} al consumir (ausente o
 * distinto de 1 va a DLT).
 *
 * @param eventId único por evento, para idempotencia
 * @param eventType tipo de evento en MAYÚSCULAS con guión bajo
 * @param eventVersion versión del contrato del payload, siempre 1
 * @param timestamp momento UTC del hecho con offset obligatorio
 * @param producer microservicio que publicó el evento
 * @param organizationId organización propietaria del evento
 * @param payload cuerpo específico del evento
 * @param unknownFields campos desconocidos en el envelope
 * @param <T> tipo del payload
 */
@SuppressWarnings("PMD.CommentSize")
public record EventEnvelope<T>(
        @JsonProperty("event_id") @NotNull UUID eventId,
        @JsonProperty("event_type") @NotNull @Pattern(regexp = EventEnvelope.EVENT_TYPE_PATTERN)
        String eventType,
        @JsonProperty("event_version") Integer eventVersion,
        @JsonProperty("timestamp") @JsonFormat(shape = JsonFormat.Shape.STRING)
        @JsonDeserialize(using = StrictTimestampDeserializer.class) @NotNull Instant timestamp,
        @JsonProperty("producer") @NotNull String producer,
        @JsonProperty("organization_id") @JsonInclude(JsonInclude.Include.NON_NULL) UUID organizationId,
        @JsonProperty("payload") @NotNull T payload,
        @JsonAnySetter @JsonAnyGetter Map<String, Object> unknownFields
) {

    /** {@code eventType}: MAYÚSCULAS con {@code _} (SNAKE), p. ej. {@code CHALLENGE_COMPLETED}. */
    public static final String EVENT_TYPE_PATTERN = "[A-Z][A-Z0-9]*(_[A-Z0-9]+)*";

    /** Versión de contrato vigente (contratos-kafka v3, §2). */
    public static final int EVENT_VERSION = 1;

    /** Constructor compacto para garantizar mapa no nulo. */
    public EventEnvelope {
        if (unknownFields == null) {
            unknownFields = Map.of();
        }
    }

    /**
     * Constructor de conveniencia sin campos desconocidos.
     * @param id único por evento
     * @param type tipo de evento
     * @param version versión del contrato del payload
     * @param ts momento UTC del hecho
     * @param prod microservicio productor
     * @param body cuerpo del evento
     */
    public EventEnvelope(UUID id, String type, Integer version, Instant ts, String prod, T body) {
        this(id, type, version, ts, prod, null, body, Map.of());
    }

    /**
     * Constructor for organization-scoped events.
     * @param id unique event id
     * @param type event type
     * @param version event payload version
     * @param ts event timestamp
     * @param prod event producer
     * @param organizationIdValue persisted owner organization
     * @param body event payload
     */
    public EventEnvelope(UUID id, String type, Integer version, Instant ts, String prod,
                         UUID organizationIdValue, T body) {
        this(id, type, version, ts, prod, organizationIdValue, body, Map.of());
    }

    /**
     * Indica si los 6 campos obligatorios están presentes.
     * No es dato del contrato: se excluye de Jackson.
     * @return true si ningún campo obligatorio es nulo
     */
    @JsonIgnore
    public boolean isComplete() {
        return eventId != null && eventType != null && eventVersion != null && timestamp != null
                && producer != null && payload != null;
    }

    /**
     * Nombres de campos desconocidos en el envelope.
     * @return conjunto de nombres de campos desconocidos
     */
    public Set<String> unknownFieldNames() {
        return unknownFields != null ? unknownFields.keySet() : Collections.emptySet();
    }
}
