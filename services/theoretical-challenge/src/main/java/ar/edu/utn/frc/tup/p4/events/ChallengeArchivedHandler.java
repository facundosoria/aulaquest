package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEventException;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeLifecycleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

/** Consume exclusivamente el archivado canonico del Motor; no produce eventos nuevos. */
@Component
@RequiredArgsConstructor
@Slf4j
public class ChallengeArchivedHandler {
    /** Hecho ya publicado por el Motor. */
    private static final String EVENT_TYPE = "CHALLENGE_ARCHIVED";
    /** Parser compartido del wire. */
    private final JsonMapper mapper;
    /** Estado local del desafio. */
    private final ChallengeLifecycleService lifecycle;
    /** Deduplicacion transaccional. */
    private final ProcessedEventRepository processed;
    /** Instante de procesamiento. */
    private final Clock clock;
    /** HU112: organizacion que afirma el evento, en el sobre y en el header. */
    private final EventOrganizationCheck organizations;

    /**
     * Valida el sobre antes de aplicar su baja y confirmar su id en la misma transaccion.
     *
     * <p>HU112: el evento tiene que traer su organizacion en el sobre o en el header; si vienen los dos, son iguales.
     * Sin ella se rechaza para que se reintente y vaya a la DLT. La idempotencia es por {@code (organization_id, event_id)}.</p>
     * @param raw sobre JSON
     * @param headerOrganization header {@code organization_id} de Kafka, o {@code null}
     */
    @Transactional
    public void handle(final String raw, final String headerOrganization) {
        final Archive archive = parse(raw);
        if (archive == null) {
            return;
        }
        final UUID organizationId = organizations.requireOrganization(archive.root(), headerOrganization);
        if (processed.existsById(new ProcessedEventEntity.Key(organizationId, archive.eventId()))) {
            return;
        }
        lifecycle.deactivate(organizationId, archive.challengeId(), archive.actorId(), archive.at());
        processed.saveAndFlush(new ProcessedEventEntity(organizationId, archive.eventId(), EVENT_TYPE,
                clock.instant()));
    }

    private Archive parse(final String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        final JsonNode root;
        try {
            root = mapper.readTree(raw);
        } catch (JacksonException notJson) {
            // El topico es de toda la plataforma: un texto que no es JSON no se puede atribuir a este evento.
            log.warn("Mensaje que no es JSON; se descarta sin modificar el desafio");
            return null;
        }
        if (root == null || !EVENT_TYPE.equals(root.path("event_type").asText())
                || !AttemptExpiredHandler.ENGINE_PRODUCER.equals(root.path("producer").asText())
                || !root.path("event_version").isIntegralNumber()
                || !root.path("event_version").canConvertToInt()
                || root.path("event_version").asInt() != AttemptExpiredHandler.SUPPORTED_VERSION) {
            return null;
        }
        try {
            final JsonNode payload = root.path("payload");
            return new Archive(UUID.fromString(root.path("event_id").asText()),
                    UUID.fromString(payload.path("challenge_id").asText()),
                    UUID.fromString(payload.path("performed_by_user_id").asText()).toString(),
                    Instant.parse(payload.path("archived_at").asText()),
                    Instant.parse(root.path("timestamp").asText()), root);
        } catch (IllegalArgumentException | DateTimeParseException invalid) {
            // Es nuestro y no se lee: a la DLT sin reintentos, para corregirlo y reinyectarlo.
            throw new InvalidEventException("CHALLENGE_ARCHIVED con ids o fechas invalidos", invalid);
        }
    }

    /**
     * Datos validados del evento.
     * @param eventId idempotencia
     * @param challengeId desafio
     * @param actorId responsable
     * @param at instante de baja
     * @param eventAt instante del sobre, validado junto con el payload
     * @param root sobre completo, para leer su organizacion
     */
    private record Archive(UUID eventId, UUID challengeId, String actorId, Instant at, Instant eventAt,
                           JsonNode root) {
    }
}
