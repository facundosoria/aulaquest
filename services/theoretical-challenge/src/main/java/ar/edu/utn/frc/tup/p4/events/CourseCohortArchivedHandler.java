package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.entities.CourseCohortStateEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEventException;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortStateRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * CI-54 - Proyecta el archivado de una cohorte que publica Cursos (HU51).
 *
 * <p>Lee {@code COURSE_COHORT_ARCHIVED} del topico {@code courses.events} con el sobre canonico de
 * {@code contratos-kafka} v11 (snake_case, {@code event_version} 1) y su payload
 * ({@code course_cohort_id}, {@code course_base_id}, {@code archived_at}). Solo lo acepta del {@code producer}
 * de Cursos ({@code app.events.courses-producer}, el de contratos-kafka v13 §4.7) y con un {@code event_id} UUID:
 * un archivado bloquea todas las ediciones del curso, asi que un sobre de otro servicio, o sin identidad, no lo
 * dispara.</p>
 *
 * <p>Separado del listener de Kafka para probarlo sin broker. Reintentar un sobre roto no lo arregla: lo que no es
 * JSON, es de otro tipo o de una version no soportada se descarta; un archivado con ids o fecha ilegibles lanza
 * {@link ar.edu.utn.frc.tup.p4.exceptions.InvalidEventException} y va a la DLT sin reintentos. Una falla de la base
 * se propaga y Kafka reintenta. Es idempotente: la
 * cohorte (con su organizacion, HU112) es la clave de la fila y el primer archivado que llega queda.</p>
 *
 * <p>HU112: the event must assert an organization in its envelope or Kafka header. The cohort belongs to the
 * organization of the local rows that use it (contents and bank questions), when such rows exist; otherwise it
 * belongs to the organization asserted by the event. An event for another organization never blocks these rows.
 * Rows of two organizations on one cohort cannot be told apart and the event is ignored.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CourseCohortArchivedHandler {

    /** La unica version del sobre que admite el contrato. */
    static final int SUPPORTED_VERSION = 1;

    /** Para leer el sobre. */
    private final JsonMapper mapper;

    /** El nombre configurable del tipo de archivado. */
    private final PlatformEventProperties properties;

    /** La proyeccion. */
    private final CourseCohortStateRepository states;

    /** Reloj reemplazable en tests. */
    private final Clock clock;

    /** HU112: whether the event may act on the cohort's organization. */
    private final EventOrganizationCheck organizations;

    /**
     * Procesa un mensaje de {@code courses.events} sin header de organizacion.
     *
     * @param raw el valor del mensaje, el sobre en JSON
     * @return si el mensaje archivo una cohorte que no figuraba archivada
     */
    public boolean handle(final String raw) {
        return handle(raw, null);
    }

    /**
     * Procesa un mensaje de {@code courses.events}.
     *
     * @param raw                el valor del mensaje, el sobre en JSON
     * @param headerOrganization HU112: the {@code organization_id} Kafka header, or {@code null}
     * @return si el mensaje archivo una cohorte que no figuraba archivada
     */
    public boolean handle(final String raw, final String headerOrganization) {
        final Optional<JsonNode> envelope = parse(raw);
        if (envelope.isEmpty()) {
            return false;
        }
        final JsonNode root = envelope.get();
        if (!properties.getCourseCohortArchivedEventType().equals(root.path("event_type").asText(""))) {
            // El topico es de todo el dominio Cursos: altas, inscripciones, docentes.
            return false;
        }
        if (!properties.getCoursesProducer().equals(root.path("producer").asText(""))) {
            log.warn("[HU51] COURSE_COHORT_ARCHIVED de un producer que no es Cursos, se descarta | producer={}",
                    root.path("producer").asText(""));
            return false;
        }
        // HU112: a relevant unscoped event must reach retry and dead-letter handling.
        final UUID assertedOrganization = organizations.requireOrganization(root, headerOrganization);
        final JsonNode payload = root.path("payload");
        final Optional<UUID> eventId = uuid(root.path("event_id"));
        final Optional<UUID> cohortId = uuid(payload.path("course_cohort_id"));
        final Optional<Instant> archivedAt = instant(payload.path("archived_at"));
        if (!root.path("event_version").isIntegralNumber() || root.path("event_version").asInt(-1) != SUPPORTED_VERSION) {
            // Contrato v13: una version que no sabemos leer se descarta.
            log.warn("[HU51] Version de COURSE_COHORT_ARCHIVED no soportada, se descarta | eventId={}",
                    root.path("event_id").asText(""));
            return false;
        }
        if (eventId.isEmpty() || cohortId.isEmpty() || archivedAt.isEmpty()) {
            throw new InvalidEventException("COURSE_COHORT_ARCHIVED sin event_id, course_cohort_id o archived_at valido");
        }
        final Optional<UUID> organization = organizationOf(cohortId.get(), assertedOrganization);
        if (organization.isEmpty()
                || !organizations.allows(assertedOrganization, organization.get(), eventId.get())) {
            return false;
        }
        if (states.existsByCourseCohortIdAndOrganizationIdAndDeletedAtIsNull(cohortId.get(), organization.get())) {
            log.info("[HU51] La cohorte ya figuraba archivada | cohorte={}", cohortId.get());
            return false;
        }
        try {
            states.saveAndFlush(new CourseCohortStateEntity(cohortId.get(), organization.get(), archivedAt.get(),
                    clock.instant()));
        } catch (DataIntegrityViolationException ex) {
            log.info("[HU51] Otro consumidor proyecto el mismo archivado | cohorte={}", cohortId.get());
            return false;
        }
        log.info("[HU51] Cohorte archivada: sus preguntas ya no se editan | cohorte={}", cohortId.get());
        return true;
    }

    /**
     * HU112 - The organization the cohort belongs to here.
     *
     * @param cohortId           the cohort of the event
     * @param assertedOrganization the organization asserted by the event
     * @return the organization of its local rows; for a cohort nobody uses yet, the asserted one; empty if rows of
     *         two organizations use it
     */
    private Optional<UUID> organizationOf(final UUID cohortId, final UUID assertedOrganization) {
        final Set<UUID> local = new HashSet<>(states.findContentOrganizations(cohortId));
        local.addAll(states.findItemOrganizations(cohortId));
        if (local.isEmpty()) {
            return Optional.of(assertedOrganization);
        }
        final UUID owner = local.iterator().next();
        if (!Set.of(owner).equals(local)) {
            log.warn("[HU112] Cohorte usada por mas de una organizacion, se descarta el archivado | cohorte={}",
                    cohortId);
            return Optional.empty();
        }
        return Optional.of(owner);
    }

    /**
     * El sobre como objeto JSON, o vacio si no lo es.
     *
     * @param raw el texto del mensaje
     * @return el sobre
     */
    private Optional<JsonNode> parse(final String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            final JsonNode node = mapper.readTree(raw);
            return node != null && node.isObject() ? Optional.of(node) : Optional.empty();
        } catch (JacksonException ex) {
            log.warn("[HU51] Mensaje de courses.events que no es JSON, se descarta");
            return Optional.empty();
        }
    }

    /**
     * Un UUID en texto.
     *
     * @param node el campo
     * @return el UUID, o vacio si no lo es
     */
    private static Optional<UUID> uuid(final JsonNode node) {
        if (!node.isString()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(node.asText()));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    /**
     * Un instante ISO-8601.
     *
     * @param node el campo
     * @return el instante, o vacio si no lo es
     */
    private static Optional<Instant> instant(final JsonNode node) {
        if (!node.isString()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Instant.parse(node.asText()));
        } catch (DateTimeParseException ex) {
            return Optional.empty();
        }
    }
}
