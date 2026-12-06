package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEventException;
import ar.edu.utn.frc.tup.p4.models.OnTimeLimit;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;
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
import java.util.Optional;
import java.util.UUID;

/**
 * HU66 y HU82: un sobre del bus de la plataforma que dice que el motor vencio un intento.
 *
 * <p>Son dos vencimientos distintos. {@code ATTEMPT_EXPIRED} (HU66) es el de un intento que el
 * alumno no entrego: se cierra como una entrega. {@code CHALLENGE_ABORTED} con
 * {@code closure_reason = EXPIRED} (HU82) es el de una entrega que el profesor no corrigio a
 * tiempo: la correccion vence y no se acepta mas nota.</p>
 *
 * <p>Contratos Kafka v8 (#84): el sobre y el payload se leen exclusivamente en snake_case.
 * El tipo de contenido sale de {@code content_type}; {@code challenge_type} es NORMAL, LIVES o LLM.</p>
 *
 * <p>Separado del listener de Kafka para poder probarlo sin broker. Reintentar un sobre roto no
 * lo arregla (CA4): lo que no es JSON, es de otro tipo o de una version no soportada se descarta.
 * Un vencimiento con ids ilegibles lanza {@link InvalidEventException} y va a la DLT sin reintentos,
 * para no perderlo. Lo que si puede fallar es la base; eso se propaga y Kafka reintenta.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AttemptExpiredHandler {

    /** La unica version del payload de vencimiento que sabemos leer. */
    static final int SUPPORTED_VERSION = 1;

    /** HU82: el unico tipo de contenido cuyo cierre es nuestro. */
    static final String THEORETICAL = "THEORETICAL";

    /** HU82: el motivo de cierre del vencimiento de la correccion. */
    static final String EXPIRED = "EXPIRED";

    /** HU102: la correccion vencio (HU82). Es lo que vale cuando no viene cause. */
    static final String CORRECTION_DEADLINE = "CORRECTION_DEADLINE";

    /** HU102: vencio con on_time_limit CLOSE y el motor cerro sin entrega. */
    static final String TIME_LIMIT_CLOSE = "TIME_LIMIT_CLOSE";

    /** HU102: el motor rechazo una entrega tardia por su late_policy. */
    static final String LATE_DELIVERY_REJECTED = "LATE_DELIVERY_REJECTED";

    /** El Motor es el unico productor autorizado a cerrar intentos por este listener. */
    static final String ENGINE_PRODUCER = "tema-03-challenges-service";

    /** Para leer el sobre. */
    private final JsonMapper mapper;

    /** El nombre configurable del tipo de vencimiento. */
    private final PlatformEventProperties properties;

    /** El mismo cierre que la entrega del alumno (HU65). */
    private final EvaluationService evaluations;

    /** Los eventId ya aplicados. */
    private final ProcessedEventRepository processed;

    /** HU112: the organization of the attempt an event names. */
    private final DraftAttemptRepository drafts;

    /** HU112: whether the event may act on a row of the attempt's organization. */
    private final EventOrganizationCheck organizations;

    /** Reloj reemplazable en tests. */
    private final Clock clock;

    /**
     * Procesa un mensaje del topico sin header de organizacion.
     *
     * @param raw el valor del mensaje, el sobre en JSON
     * @return si este mensaje cerro un intento
     */
    public boolean handle(final String raw) {
        return handle(raw, null);
    }

    /**
     * Procesa un mensaje del topico.
     *
     * <p>HU112: before claiming idempotency the event's organization (envelope {@code organization_id} and the
     * Kafka header, which must agree) is required and compared with the organization of the local attempt. A
     * different one is ignored without effects. Idempotency is per {@code (organization_id, event_id)}.</p>
     *
     * @param raw          el valor del mensaje, el sobre en JSON
     * @param headerOrganization the {@code organization_id} Kafka header, or {@code null}
     * @return si este mensaje cerro un intento
     */
    public boolean handle(final String raw, final String headerOrganization) {
        final Optional<JsonNode> envelope = parse(raw);
        if (envelope.isEmpty()) {
            return false;
        }
        final JsonNode root = envelope.get();
        if (!ENGINE_PRODUCER.equals(root.path("producer").asText())) {
            return false;
        }
        final String type = root.path("event_type").asText("");
        if (type.isEmpty()) {
            // Un sobre del Motor sin event_type es el formato anterior (camelCase): se descarta, pero se deja rastro.
            log.warn("[HU66] Sobre del motor sin event_type, se descarta | eventId={}", root.path("event_id").asText(""));
            return false;
        }
        final JsonNode payload = root.path("payload");
        final boolean attemptExpired = properties.getAttemptExpiredEventType().equals(type)
                && isTheoreticalOrUntyped(payload);
        final boolean correctionExpired = properties.getChallengeAbortedEventType().equals(type)
                && isCorrectionExpiry(payload);
        if (!attemptExpired && !correctionExpired) {
            // El topico es de toda la plataforma: casi todo lo que pasa no es para nosotros.
            return false;
        }
        // HU112: reject a relevant unscoped event before treating any malformed payload as ignorable.
        final UUID eventOrganization = organizations.requireOrganization(root, headerOrganization);
        final int version = root.path("event_version").asInt(-1);
        final Optional<UUID> eventId = uuid(root.path("event_id"));
        final Optional<UUID> attemptId = uuid(payload.path("id_attempt"));
        if (!isSupportedVersion(root.path("event_version"))) {
            // Contrato v13: una version que no sabemos leer se descarta.
            log.warn("[HU66] Version de vencimiento no soportada, se descarta | tipo={} version={}", type, version);
            return false;
        }
        requireIds(type, eventId, attemptId);
        // HU112: the organization is the one of the local attempt; an unknown attempt has none and changes nothing.
        final Optional<UUID> organizationId = drafts.findOrganizationIdByDeliveryId(attemptId.get());
        if (organizationId.isEmpty()) {
            log.warn("[HU112] Vencimiento de un intento desconocido, se descarta | eventId={} attemptId={}",
                    eventId.get(), attemptId.get());
            return false;
        }
        if (!organizations.allows(eventOrganization, organizationId.get(), eventId.get())) {
            return false;
        }
        if (processed.existsById(new ProcessedEventEntity.Key(organizationId.get(), eventId.get()))) {
            log.info("[HU66] Evento repetido, se ignora | eventId={}", eventId.get());
            return false;
        }
        final boolean closed = attemptExpired
                ? evaluations.expire(attemptId.get(), onTimeLimit(payload.path("on_time_limit")),
                        instant(payload.path("expired_at")))
                : aborted(attemptId.get(), payload);
        try {
            processed.saveAndFlush(new ProcessedEventEntity(organizationId.get(), eventId.get(), type,
                    clock.instant()));
        } catch (DataIntegrityViolationException ex) {
            log.info("[HU66] Otro consumidor proceso el mismo evento | eventId={}", eventId.get());
        }
        return closed;
    }

    /**
     * HU102: un {@code CHALLENGE_ABORTED} con {@code EXPIRED} trae {@code cause} para distinguir los
     * tres cierres del motor (acuerdo con G09 del 16/10). Sin {@code cause}, como el motor de antes,
     * es el vencimiento de la correccion (HU82).
     *
     * @param attemptId el intento
     * @param payload   el payload del sobre
     * @return si el aviso cambio algo
     */
    private boolean aborted(final UUID attemptId, final JsonNode payload) {
        final String cause = causeOf(payload);
        if (cause.isEmpty() || CORRECTION_DEADLINE.equals(cause)) {
            return evaluations.expireCorrectionByEngine(attemptId);
        }
        if (TIME_LIMIT_CLOSE.equals(cause)) {
            return evaluations.closeByEngine(attemptId);
        }
        if (LATE_DELIVERY_REJECTED.equals(cause)) {
            return evaluations.rejectLateDelivery(attemptId);
        }
        log.warn("[HU102] cause desconocido en CHALLENGE_ABORTED, se ignora | attemptId={} cause={}", attemptId, cause);
        return false;
    }

    // El acuerdo con G09 no fija si cause va junto a closure_reason (en result) o en el payload: se leen los dos.
    private static String causeOf(final JsonNode payload) {
        final String inResult = payload.path("result").path("cause").asText("");
        return inResult.isEmpty() ? payload.path("cause").asText("") : inResult;
    }

    private Optional<JsonNode> parse(final String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            final JsonNode node = mapper.readTree(raw);
            return node != null && node.isObject() ? Optional.of(node) : Optional.empty();
        } catch (JacksonException ex) {
            log.warn("[HU66] Mensaje que no es JSON, se descarta");
            return Optional.empty();
        }
    }

    /**
     * Issue del motor (bug 3): el motor vence intentos de todos los tipos, y uno practico no es
     * nuestro: buscarlo daba un WARN y una fila inutil en {@code processed_event}. Se descarta solo
     * si el sobre dice que el contenido no es teorico; sin {@code content_type} (el
     * {@code ATTEMPT_EXPIRED { id_attempt }} original de la HU66) se procesa como siempre.
     *
     * @param payload el payload del sobre
     * @return si el vencimiento puede ser de un intento teorico
     */
    private static boolean isTheoreticalOrUntyped(final JsonNode payload) {
        final String contentType = payload.path("content_type").asText("");
        return contentType.isEmpty() || THEORETICAL.equals(contentType);
    }

    /**
     * HU82: un {@code CHALLENGE_ABORTED} es nuestro solo si cierra por vencimiento un contenido
     * teorico. Una anulacion ({@code CANCELLED}) o un abandono no tocan la correccion.
     *
     * @param payload el payload del sobre
     * @return si es el vencimiento de una correccion teorica
     */
    private static boolean isCorrectionExpiry(final JsonNode payload) {
        return THEORETICAL.equals(payload.path("content_type").asText(""))
                && EXPIRED.equals(payload.path("result").path("closure_reason").asText(""));
    }

    /**
     * HU102: la accion al vencer que trae {@code ATTEMPT_EXPIRED}. Si falta o no se reconoce, vale la
     * de la apertura del intento.
     *
     * @param node el campo {@code on_time_limit}
     * @return la accion, o {@code null}
     */
    private static OnTimeLimit onTimeLimit(final JsonNode node) {
        if (!node.isString()) {
            return null;
        }
        try {
            return OnTimeLimit.valueOf(node.asText());
        } catch (IllegalArgumentException ex) {
            log.warn("[HU102] on_time_limit desconocido en ATTEMPT_EXPIRED, vale el de la apertura | valor={}",
                    node.asText());
            return null;
        }
    }

    /**
     * HU102: el {@code expired_at} del evento, en UTC. Si falta o no se entiende, vale el plazo de la
     * apertura.
     *
     * @param node el campo {@code expired_at}
     * @return el instante, o {@code null}
     */
    private static Instant instant(final JsonNode node) {
        if (!node.isString()) {
            return null;
        }
        try {
            return Instant.parse(node.asText());
        } catch (DateTimeParseException ex) {
            log.warn("[HU102] expired_at invalido en ATTEMPT_EXPIRED, vale el plazo de la apertura | valor={}",
                    node.asText());
            return null;
        }
    }

    /**
     * Un vencimiento nuestro sin sus ids no se puede aplicar ni descartar: va a la DLT sin reintentos.
     *
     * @param type      el event_type, para el mensaje
     * @param eventId   el event_id leido
     * @param attemptId el id_attempt leido
     */
    private static void requireIds(final String type, final Optional<UUID> eventId, final Optional<UUID> attemptId) {
        if (eventId.isEmpty() || attemptId.isEmpty()) {
            throw new InvalidEventException(type + " sin event_id o id_attempt valido");
        }
    }

    private static boolean isSupportedVersion(final JsonNode version) {
        return version.isIntegralNumber() && version.canConvertToInt() && version.asInt() == SUPPORTED_VERSION;
    }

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
}
