package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

/**
 * El sobre comun de los eventos del bus de la plataforma (contrato del Tema 11).
 *
 * <p>Es el mismo sobre que publica el G05 ({@code practical-challenge-service}):
 * el motor consume a los dos correctores con un solo lector, y solo el
 * {@code producer} dice de quien viene el evento. El JSON va en snake_case,
 * declarado en cada campo: el mapper compartido no tiene una estrategia que
 * renombre, porque tambien serializa el API y lo que queda guardado.</p>
 *
 * @param eventId      identificador del evento; el consumidor deduplica con el
 * @param eventType    el tipo, por ejemplo {@code CHALLENGE_CORRECTED}
 * @param eventVersion la version del payload de ese tipo
 * @param timestamp    cuando ocurrio el hecho, en UTC
 * @param producer     el servicio que lo publica
 * @param organizationId HU112: the organization of the aggregate, from its persisted row. contratos-kafka v13 (§2)
 *                     requires it on tenant events, with the same value in the Kafka header; event_version stays 1
 * @param payload      el cuerpo propio de cada tipo
 * @param <T>          el tipo del payload
 */
public record EventEnvelope<T>(
        @JsonProperty("event_id") UUID eventId,
        @JsonProperty("event_type") String eventType,
        @JsonProperty("event_version") int eventVersion,
        Instant timestamp,
        String producer,
        @JsonProperty("organization_id") UUID organizationId,
        T payload
) {
}
