package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.telemetry.TelemetryBatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.telemetry.TelemetryBatchRequest.TelemetryEventRequest;
import ar.edu.utn.frc.tup.p4.entities.AttemptTelemetryEventEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.models.TelemetryEventType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTelemetryEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptTelemetryRateLimiter;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** HU113: valida, limita y persiste lotes idempotentes de telemetría del intento propio.
 * Un intento ajeno responde 404, igual que uno inexistente (D8); las fechas son {@code Instant} (CI-76). */
@Service
public class AttemptTelemetryService {
    /** Máximo de bytes del cuerpo de un lote, incluido el JSON. */
    public static final int MAX_BATCH_BYTES = 256 * 1024;
    /** Mensaje del 413 cuando el cuerpo pasa de {@link #MAX_BATCH_BYTES}. */
    private static final String BODY_TOO_LARGE = "el cuerpo supera 256 KB";
    /** Máximo de eventos admitidos en un lote. */
    private static final int MAX_EVENTS = 200;
    /**
     * H-07: cuánto puede adelantarse el {@code client_ts} respecto del reloj del servidor. Un reloj del cliente
     * más adelantado que esto no se acepta: sus eventos quedarían fechados en el futuro.
     */
    private static final Duration MAX_CLIENT_AHEAD = Duration.ofMinutes(5);
    /**
     * H-07: cuánto puede atrasarse el {@code client_ts} respecto del reloj del servidor. Pasado este plazo el lote
     * se considera viejo o mal fechado, y no se guarda.
     */
    private static final Duration MAX_CLIENT_BEHIND = Duration.ofHours(24);
    /** Tipos de evento que no refieren una pregunta. */
    private static final Set<TelemetryEventType> WINDOW_TYPES = Set.of(TelemetryEventType.VISIBILITY_HIDDEN,
            TelemetryEventType.VISIBILITY_VISIBLE, TelemetryEventType.WINDOW_BLUR, TelemetryEventType.WINDOW_FOCUS);
    /** Validaciones compartidas de los datos libres del evento. */
    private final TelemetryPayloadValidator payloadValidator;
    /** Guarda compartida del dueño, bloqueo y estado del intento. */
    private final AttemptWriteGuard writeGuard;
    /** Composiciones que relacionan el intento con sus preguntas. */
    private final ContentRepository contents;
    /** Persistencia de hechos de telemetría. */
    private final AttemptTelemetryEventRepository events;
    /** Límite de lotes por minuto. */
    private final AttemptTelemetryRateLimiter rateLimiter;
    /** Mapper del contrato JSON. */
    private final JsonMapper mapper;
    /** Reloj de servidor inyectado. */
    private final Clock clock;

    /**
     * Construye el servicio de ingesta.
     * @param validator validación del contenido de cada evento
     * @param attemptWriteGuard validación compartida del intento
     * @param contentRepository composiciones con sus preguntas
     * @param eventRepository persistencia de eventos
     * @param limiter límite de lotes por minuto
     * @param jsonMapper serialización de datos
     * @param appClock reloj del servicio
     */
    public AttemptTelemetryService(final TelemetryPayloadValidator validator,
                                   final AttemptWriteGuard attemptWriteGuard, final ContentRepository contentRepository,
                                   final AttemptTelemetryEventRepository eventRepository,
                                   final AttemptTelemetryRateLimiter limiter, final JsonMapper jsonMapper,
                                   final Clock appClock) {
        this.payloadValidator = validator;
        this.writeGuard = attemptWriteGuard;
        this.contents = contentRepository;
        this.events = eventRepository;
        this.rateLimiter = limiter;
        this.mapper = jsonMapper;
        this.clock = appClock;
    }

    /**
     * Guarda un lote válido y devuelve cuántos eventos se insertaron de verdad. Una secuencia que ya estaba guardada
     * (un reintento, o el mismo lote enviado de nuevo) no cuenta: H-07.
     * @param studentId alumno autenticado por el gateway
     * @param attemptId intento de la ruta
     * @param request lote recibido
     * @param rawBodyBytes tamaño original del cuerpo, o negativo si no está disponible
     * @return cantidad de eventos realmente insertados
     */
    @Transactional
    public int accept(final String studentId, final UUID attemptId, final TelemetryBatchRequest request,
                      final long rawBodyBytes) {
        final DraftAttemptEntity draft = writeGuard.lockOwnConcealed(attemptId, studentId);
        writeGuard.requireOpen(draft, attemptId);
        writeGuard.requireWritable(draft, attemptId);
        if (rawBodyBytes > MAX_BATCH_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, BODY_TOO_LARGE);
        }
        final List<Instant> validatedTimestamps = validateBatch(request);
        final Set<Long> validVersions = contents.findComposedVersionIds(draft.getContentId());
        for (final TelemetryEventRequest event : request.events()) {
            if (event.itemVersionId() != null && !validVersions.contains(event.itemVersionId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "item_version_id: la versión no pertenece al contenido del intento");
            }
            if (!WINDOW_TYPES.contains(event.type()) && event.itemVersionId() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "item_version_id: es obligatorio para eventos de pregunta");
            }
        }
        rateLimiter.acquire(attemptId);
        return persistNewEvents(attemptId, request.events(), validatedTimestamps);
    }

    private List<Instant> validateBatch(final TelemetryBatchRequest request) {
        if (request.events().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "events: debe incluir al menos un evento");
        }
        if (request.events().size() > MAX_EVENTS) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "events: el lote admite hasta 200 eventos");
        }
        final int bodyBytes = mapper.writeValueAsString(request).getBytes(StandardCharsets.UTF_8).length;
        if (bodyBytes > MAX_BATCH_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, BODY_TOO_LARGE);
        }
        final List<Instant> timestamps = payloadValidator.validate(request);
        requireClientWindow(timestamps);
        requireSameContentForRepeatedSequences(request.events());
        return timestamps;
    }

    /**
     * H-07: el {@code client_ts} tiene que caer entre {@link #MAX_CLIENT_BEHIND} antes y {@link #MAX_CLIENT_AHEAD}
     * despues del reloj del servidor. Fuera de esa ventana el evento se rechaza, no se guarda con una fecha falsa.
     * @param timestamps instantes del lote, en el orden del lote
     * @throws ResponseStatusException 400 si algun instante queda fuera de la ventana
     */
    private void requireClientWindow(final List<Instant> timestamps) {
        final Instant now = clock.instant();
        final Instant earliest = now.minus(MAX_CLIENT_BEHIND);
        final Instant latest = now.plus(MAX_CLIENT_AHEAD);
        for (final Instant timestamp : timestamps) {
            if (timestamp.isBefore(earliest) || timestamp.isAfter(latest)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "client_ts: fuera de la ventana permitida (hasta 5 minutos adelante y 24 horas atras del servidor)");
            }
        }
    }

    /**
     * H-07: una secuencia repetida dentro del mismo lote solo es válida si repite el mismo hecho (un reenvío). Con
     * otro contenido es un error del cliente y el lote se rechaza entero.
     * @param batch eventos del lote
     * @throws ResponseStatusException 400 si una secuencia aparece dos veces con contenido distinto
     */
    private static void requireSameContentForRepeatedSequences(final List<TelemetryEventRequest> batch) {
        final Map<Long, TelemetryEventRequest> bySequence = new LinkedHashMap<>();
        for (final TelemetryEventRequest event : batch) {
            final TelemetryEventRequest previous = bySequence.putIfAbsent(event.seq(), event);
            if (previous != null && !previous.equals(event)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "seq: la secuencia " + event.seq() + " se repite en el lote con otro contenido");
            }
        }
    }

    private int persistNewEvents(final UUID attemptId, final List<TelemetryEventRequest> batch,
                                 final List<Instant> clientTimestamps) {
        final Map<Long, TelemetryEventRequest> unique = new LinkedHashMap<>();
        final Map<Long, Instant> timestampsBySequence = new LinkedHashMap<>();
        for (int index = 0; index < batch.size(); index++) {
            final TelemetryEventRequest event = batch.get(index);
            unique.putIfAbsent(event.seq(), event);
            timestampsBySequence.putIfAbsent(event.seq(), clientTimestamps.get(index));
        }
        final Instant serverAt = clock.instant();
        final List<AttemptTelemetryEventEntity> fresh = new ArrayList<>();
        for (final TelemetryEventRequest event : unique.values()) {
            fresh.add(new AttemptTelemetryEventEntity(attemptId, event.seq(), event.type(),
                    timestampsBySequence.get(event.seq()), serverAt, event.itemVersionId(),
                    mapper.writeValueAsString(event.data())));
        }
        return fresh.isEmpty() ? 0 : events.insertBatch(fresh);
    }
}
