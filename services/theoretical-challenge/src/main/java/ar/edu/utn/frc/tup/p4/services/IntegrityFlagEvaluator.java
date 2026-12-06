package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.IntegrityThresholds;
import ar.edu.utn.frc.tup.p4.entities.AttemptTelemetryEventEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagEntity;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagCode;
import ar.edu.utn.frc.tup.p4.models.TelemetryEventType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTelemetryEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.services.impl.TelemetryEventData.FROM_STATEMENT;
import static ar.edu.utn.frc.tup.p4.services.impl.TelemetryEventData.INSERTED;
import static ar.edu.utn.frc.tup.p4.services.impl.TelemetryEventData.INTERNAL;
import static ar.edu.utn.frc.tup.p4.services.impl.TelemetryEventData.KEYSTROKES;
import static ar.edu.utn.frc.tup.p4.services.impl.TelemetryEventData.LENGTH;
import static ar.edu.utn.frc.tup.p4.services.impl.TelemetryEventData.WINDOW_MS;

/**
 * HU113: calcula alertas humanas a partir de hechos; no modifica correcciones, notas ni eventos.
 *
 * <p>ITG-03 / TRX-02: el calculo corre desde {@link IntegrityEvaluationJobs}, fuera de la transaccion
 * del cierre. Un fallo deja la entrega confirmada y la tarea pendiente para reintentar.</p>
 */
@Slf4j
@Service
public class IntegrityFlagEvaluator {
    /** Milisegundos por segundo, para pasar la ventana del tipeo a caracteres por segundo. */
    private static final double MILLIS_PER_SECOND = 1_000.0;
    /** Muestra mínima, en caracteres tipeados, para evaluar velocidad de tipeo. */
    private static final int MIN_TYPING_SAMPLE_CHARS = 20;
    /** Capacidad inicial de las listas de evidencia. */
    private static final int JSON_ARRAY_CAPACITY = 2;
    /** Clave de ids de hechos en la evidencia guardada. */
    private static final String EVENT_IDS = "event_ids";
    /** Clave de secuencias de hechos en la evidencia guardada. */
    private static final String SEQUENCES = "seqs";
    /** Eventos recibidos del intento. */
    private final AttemptTelemetryEventRepository events;
    /** Alertas persistidas para el intento. */
    private final IntegrityFlagRepository flags;
    /** Umbrales activos para las reglas. */
    private final IntegrityThresholds thresholds;
    /** Mapper de evidencia JSON. */
    private final JsonMapper mapper;
    /** Reloj del servidor para fechar alertas. */
    private final Clock clock;
    /** QA H-06: el cierre de la entrega, fin de una salida sin vuelta. */
    private final EvaluationRepository evaluations;


    /**
     * Construye el evaluador con sus umbrales y dependencias persistentes.
     * @param eventRepository hechos guardados del intento
     * @param flagRepository persistencia de alertas
     * @param configuredThresholds umbrales activos
     * @param jsonMapper lectura y escritura JSON
     * @param appClock reloj UTC del servicio
     * @param evaluationRepository de donde sale el cierre de la entrega
     */
    public IntegrityFlagEvaluator(final AttemptTelemetryEventRepository eventRepository,
                                  final IntegrityFlagRepository flagRepository,
                                  final IntegrityThresholds configuredThresholds,
                                  final JsonMapper jsonMapper, final Clock appClock,
                                  final EvaluationRepository evaluationRepository) {
        this.events = eventRepository;
        this.flags = flagRepository;
        this.thresholds = configuredThresholds;
        this.mapper = jsonMapper;
        this.clock = appClock;
        this.evaluations = evaluationRepository;
    }

    /**
     * Evalúa el intento ya cerrado y persiste una alerta por pregunta y código en la transacción actual.
     * El barrido durable la llama fuera de la transaccion del cierre.
     * @param attemptId intento cerrado
     * @param evaluationId evaluación que produjo el cierre
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void evaluate(final UUID attemptId, final UUID evaluationId) {
        final List<AttemptTelemetryEventEntity> stream = events.findActiveByAttemptId(attemptId);
        final Map<FlagKey, Evidence> findings = new LinkedHashMap<>();
        for (int index = 0; index < stream.size(); index++) {
            final AttemptTelemetryEventEntity event = stream.get(index);
            if (event.getItemVersionId() != null) {
                // Un evento ilegible se saltea: una alerta nunca puede impedir que se cierre la entrega.
                try {
                    evaluateQuestionEvent(event, mapper.readTree(event.getData()), findings);
                } catch (JacksonException ex) {
                    log.warn("[HU113] Evento de telemetria ilegible, no se evalua | attemptId={} seq={}",
                            attemptId, event.getSequence());
                }
            }
            evaluateWindowEvents(stream, index, event, evaluationId, findings);
        }
        findings.forEach((key, evidence) -> {
            if (!flags.existsActive(attemptId, key.itemVersionId(), key.code())) {
                flags.save(new IntegrityFlagEntity(UUID.randomUUID(), attemptId, evaluationId,
                        key.itemVersionId(), key.code(), mapper.writeValueAsString(evidence.toMap()), clock.instant()));
            }
        });
    }

    private void evaluateQuestionEvent(final AttemptTelemetryEventEntity event, final JsonNode data,
                                       final Map<FlagKey, Evidence> findings) {
        switch (event.getType()) {
            case PASTE -> {
                if (!data.path(INTERNAL).asBoolean(true)
                        && data.path(LENGTH).asInt(-1) >= thresholds.pasteMinChars()) {
                    add(findings, IntegrityFlagCode.EXTERNAL_PASTE, event.getItemVersionId(), event);
                }
            }
            case COPY -> {
                if (data.path(FROM_STATEMENT).asBoolean(false)) {
                    add(findings, IntegrityFlagCode.STATEMENT_COPIED, event.getItemVersionId(), event);
                }
            }
            case INPUT_DELTA -> evaluateInput(event, data, findings);
            default -> {
                // Las fotos del texto y los tipos de ventana no llevan reglas por pregunta: la ingesta ya los valido.
            }
        }
    }

    private void evaluateInput(final AttemptTelemetryEventEntity event, final JsonNode data,
                               final Map<FlagKey, Evidence> findings) {
        final int inserted = data.path(INSERTED).asInt(-1);
        final int keystrokes = data.path(KEYSTROKES).asInt(-1);
        final int windowMs = data.path(WINDOW_MS).asInt(-1);
        if (inserted >= thresholds.burstMinChars() && inserted > 0
                && (double) keystrokes / inserted < thresholds.burstMaxKeystrokeRatio()) {
            add(findings, IntegrityFlagCode.INSERTION_BURST, event.getItemVersionId(), event);
        }
        // QA H-05: la velocidad es la de lo tipeado (caracteres que llegaron con su tecla). Un pegado o una
        // insercion sin teclas no es tipeo: lo miden el pegado externo y la rafaga, con sus propios umbrales.
        final int typed = Math.min(inserted, keystrokes);
        if (typed >= MIN_TYPING_SAMPLE_CHARS && windowMs > 0
                && typed * MILLIS_PER_SECOND / windowMs > thresholds.typingMaxCharsPerSecond()) {
            add(findings, IntegrityFlagCode.TYPING_TOO_FAST, event.getItemVersionId(), event);
        }
    }

    private void evaluateWindowEvents(final List<AttemptTelemetryEventEntity> stream, final int index,
                                      final AttemptTelemetryEventEntity departure, final UUID evaluationId,
                                      final Map<FlagKey, Evidence> findings) {
        if (!isDeparture(departure) || departure.getItemVersionId() == null) {
            return;
        }
        final AttemptTelemetryEventEntity returned = findReturn(stream, index);
        if (returned == null) {
            evaluateDepartureWithoutReturn(stream, index, departure, evaluationId, findings);
            return;
        }
        final Duration away = Duration.between(departure.getClientTs(), returned.getClientTs());
        if (away.getSeconds() >= thresholds.leftMinSeconds()) {
            add(findings, IntegrityFlagCode.LEFT_EXAM, departure.getItemVersionId(), departure, returned);
        }
        // Volver con la respuesta no necesita una salida larga: alcanza el tiempo de buscarla afuera.
        if (away.compareTo(Duration.ofSeconds(thresholds.afterLeavingMinSeconds())) < 0) {
            return;
        }
        for (int next = index + 1; next < stream.size(); next++) {
            final AttemptTelemetryEventEntity candidate = stream.get(next);
            if (candidate.getClientTs().isAfter(returned.getClientTs()
                    .plusSeconds(thresholds.afterLeavingWindow()))) {
                break;
            }
            if (!candidate.getClientTs().isBefore(returned.getClientTs())
                    && departure.getItemVersionId().equals(candidate.getItemVersionId())
                    && isExternalPasteOrBurst(candidate)) {
                add(findings, IntegrityFlagCode.ANSWER_AFTER_LEAVING, departure.getItemVersionId(),
                        departure, returned, candidate);
            }
        }
    }

    /**
     * QA H-06: una salida sin vuelta. Si despues no llego actividad del alumno, entrego afuera o se le
     * agoto el tiempo afuera: la salida dura hasta el cierre de la entrega. Las dos marcas son del reloj del
     * servidor, porque el cierre no tiene hora del cliente. Una captura de fondo ({@code ANSWER_SNAPSHOT}) o
     * una salida duplicada sin pregunta no cuentan como regreso; otra salida con pregunta la mide ella, y
     * cualquier otro hecho indica que el alumno ya estaba de vuelta.
     *
     * <p>La hora del servidor de la salida es la de llegada de su lote: la duracion medida es un minimo. El front
     * manda el lote al ocultarse la pestana (visibilitychange/pagehide, por sendBeacon), asi que esa hora es la de
     * la salida y no la de la entrega.</p>
     *
     * @param stream       los hechos del intento, en orden
     * @param index        la posicion de la salida
     * @param departure    la salida
     * @param evaluationId la entrega que cerro el intento
     * @param findings     las alertas acumuladas
     */
    private void evaluateDepartureWithoutReturn(final List<AttemptTelemetryEventEntity> stream, final int index,
                                                final AttemptTelemetryEventEntity departure, final UUID evaluationId,
                                                final Map<FlagKey, Evidence> findings) {
        if (stream.subList(index + 1, stream.size()).stream().anyMatch(candidate ->
                candidate.getType() != TelemetryEventType.ANSWER_SNAPSHOT
                        && (!isDeparture(candidate) || candidate.getItemVersionId() != null))) {
            return;
        }
        evaluations.findById(evaluationId).map(EvaluationEntity::getClosedAt)
                .filter(closedAt -> Duration.between(departure.getServerTimestamp(), closedAt).getSeconds()
                        >= thresholds.leftMinSeconds())
                .ifPresent(closedAt -> add(findings, IntegrityFlagCode.LEFT_EXAM, departure.getItemVersionId(),
                        departure));
    }

    private AttemptTelemetryEventEntity findReturn(final List<AttemptTelemetryEventEntity> stream, final int index) {
        for (int next = index + 1; next < stream.size(); next++) {
            final AttemptTelemetryEventEntity candidate = stream.get(next);
            if (isReturn(candidate)) {
                return candidate;
            }
            if (isDeparture(candidate)) {
                return null;
            }
        }
        return null;
    }

    private boolean isExternalPasteOrBurst(final AttemptTelemetryEventEntity event) {
        final JsonNode data;
        try {
            data = mapper.readTree(event.getData());
        } catch (JacksonException ex) {
            return false;
        }
        if (event.getType() == TelemetryEventType.PASTE) {
            return !data.path(INTERNAL).asBoolean(true)
                    && data.path(LENGTH).asInt(-1) >= thresholds.pasteMinChars();
        }
        return event.getType() == TelemetryEventType.INPUT_DELTA
                && data.path(INSERTED).asInt(-1) >= thresholds.burstMinChars()
                && (double) data.path(KEYSTROKES).asInt(-1) / data.path(INSERTED).asInt(0)
                < thresholds.burstMaxKeystrokeRatio();
    }

    private static boolean isDeparture(final AttemptTelemetryEventEntity event) {
        return event.getType() == TelemetryEventType.VISIBILITY_HIDDEN
                || event.getType() == TelemetryEventType.WINDOW_BLUR;
    }

    private static boolean isReturn(final AttemptTelemetryEventEntity event) {
        return event.getType() == TelemetryEventType.VISIBILITY_VISIBLE
                || event.getType() == TelemetryEventType.WINDOW_FOCUS;
    }

    private static void add(final Map<FlagKey, Evidence> findings, final IntegrityFlagCode code,
                            final Long itemVersionId, final AttemptTelemetryEventEntity... evidenceEvents) {
        final Evidence evidence = findings.computeIfAbsent(new FlagKey(itemVersionId, code), ignored -> new Evidence());
        for (final AttemptTelemetryEventEntity event : evidenceEvents) {
            evidence.add(event);
        }
    }

    /** Clave para agrupar una alerta por pregunta y regla.
     * @param itemVersionId versión de pregunta asociada
     * @param code regla que originó la alerta
     */
    private record FlagKey(Long itemVersionId, IntegrityFlagCode code) { }

    /** Acumula los ids y secuencias que justifican una alerta. */
    private static final class Evidence {
        /** Identificadores de eventos que sustentan la alerta. */
        private final List<String> ids = new ArrayList<>();
        /** Secuencias de eventos que sustentan la alerta. */
        private final List<Long> sequences = new ArrayList<>();

        private void add(final AttemptTelemetryEventEntity event) {
            if (!ids.contains(event.getId().toString())) {
                ids.add(event.getId().toString());
                sequences.add(event.getSequence());
            }
        }

        private Map<String, List<?>> toMap() {
            final Map<String, List<?>> value = new LinkedHashMap<>(JSON_ARRAY_CAPACITY);
            value.put(EVENT_IDS, ids);
            value.put(SEQUENCES, sequences);
            return value;
        }
    }
}
