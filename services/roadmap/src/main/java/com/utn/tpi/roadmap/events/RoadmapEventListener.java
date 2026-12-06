package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.services.ChallengePublicationService;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.services.RecoveryChallengeRotationService;
import lombok.extern.slf4j.Slf4j;
import com.utn.tpi.roadmap.services.recovery.CourseEventSink;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.MessageSource;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Consume cierres, bajas y rectificaciones del Motor desde {@code challenges.events}.
 * El sobre y el payload siguen el contrato vigente en snake_case. Roadmap registra
 * el XP recibido: no calcula valores de Backoffice ni procesa el formato retirado.
 * Lo malformado lanza {@link NonRetryableEventException} y va a la DLT del dominio;
 * tipos o productores ajenos y duplicados se confirman sin repetir efectos.
 * Con {@code app.kafka.enabled=false} no hay bean: los tests lo instancian a mano.
 */
@Component
@Slf4j
@ConditionalOnProperty(prefix = "app.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
public class RoadmapEventListener {

    /** Cierre de intento completado del contrato vigente del Motor. */
    private static final String CHALLENGE_COMPLETED = "CHALLENGE_COMPLETED";

    /** Aborto de intento; solo se valida y se registra. */
    private static final String CHALLENGE_ABORTED = "CHALLENGE_ABORTED";

    /** Baja de un desafío publicado en el Motor (T-32.1, issue #286 de G09). */
    private static final String CHALLENGE_ARCHIVED = "CHALLENGE_ARCHIVED";

    /** Publicación en el Motor de un desafío que estaba en borrador. */
    private static final String CHALLENGE_PUBLISHED = "CHALLENGE_PUBLISHED";

    /** Evento de revisión rectificada del resultado. */
    private static final String CHALLENGE_RESULT_RECTIFIED = "CHALLENGE_RESULT_RECTIFIED";

    /** Clave de log para un evento duplicado. */
    private static final String EVENT_DUPLICATE = "event.duplicate";

    /** Productor del evento de cierre v3; Tema 05 (Practical) también publica en {@code challenges.events}. */
    private static final String CHALLENGE_ENGINE_PRODUCER = "tema-03-challenges-service";

    /** Clave de log para payload inválido o incompleto. */
    private static final String PAYLOAD_INVALID = "event.payload-invalid";

    /** Clave de log para timestamp inválido. */
    private static final String TIMESTAMP_INVALID = "event.timestamp-invalid";

    /** Escala de nota del cierre vigente cuando no informa max_score. */
    private static final int MAX_SCORE = 100;

    /** Registra el resultado en el ledger de progreso. */
    private final ProgressService progressService;

    /** Mapper estricto específico para eventos (Decisión D-HU3-10). */
    private final ObjectMapper eventMapper;

    /** Textos de log externalizados ({@code agent.md} §3.7, RF-NFR-07). */
    private final MessageSource messages;

    /** Marca los nodos del desafío que el Motor da de baja (T-32.1). */
    private final GraphService graphService;

    /** Enciende los nodos del desafío que el Motor publica; ausente solo en tests que no lo ejercitan. */
    @Autowired
    private ChallengePublicationService challengePublication;

    /** Rota el desafío de un nodo de recuperación al cerrar cada intento LIVES. */
    private final RecoveryChallengeRotationService recoveryRotation;

    /** SSE de progreso; ausente en tests que no lo ejercitan. */
    @Autowired(required = false)
    private CourseEventSink progressStream;

    /**
     * Construye el consumidor del contrato vigente del Motor.
     * @param service servicio de progreso
     * @param graph grafo, para marcar los nodos de un desafío dado de baja
     * @param objectMapper mapper base de la aplicación
     * @param messageSource fuente de mensajes
     * @param recoveryRotationService rotación de los nodos de recuperación
     */
    @Autowired
    public RoadmapEventListener(ProgressService service, GraphService graph, ObjectMapper objectMapper,
                                MessageSource messageSource,
                                RecoveryChallengeRotationService recoveryRotationService) {
        this.progressService = service;
        this.graphService = graph;
        this.messages = messageSource;
        this.recoveryRotation = recoveryRotationService;
        this.eventMapper = configureEventMapper(objectMapper);
    }

    /**
     * Constructor de conveniencia sin rotación para tests que no la ejercitan.
     * @param service servicio de progreso
     * @param graph grafo, para marcar los nodos de un desafío dado de baja
     * @param objectMapper mapper base de la aplicación
     * @param messageSource fuente de mensajes
     */
    public RoadmapEventListener(ProgressService service, GraphService graph, ObjectMapper objectMapper,
                                MessageSource messageSource) {
        this(service, graph, objectMapper, messageSource, null);
    }

    /**
     * Constructor de conveniencia sin grafo para tests de cierre;
     * con él, un {@code CHALLENGE_ARCHIVED} falla con un error claro.
     * @param service servicio de progreso
     * @param objectMapper mapper base de la aplicación
     * @param messageSource fuente de mensajes
     */
    public RoadmapEventListener(ProgressService service, ObjectMapper objectMapper, MessageSource messageSource) {
        this(service, null, objectMapper, messageSource, null);
    }

    private static ObjectMapper configureEventMapper(ObjectMapper baseMapper) {
        ObjectMapper mapper = baseMapper.copy();
        mapper.enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
        mapper.disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
        mapper.coercionConfigFor(LogicalType.Boolean)
                .setCoercion(CoercionInputShape.String, CoercionAction.Fail);
        mapper.coercionConfigFor(LogicalType.Integer)
                .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail);
        return mapper;
    }

    /**
     * Procesa el evento de cierre v3 en su propio topic (D-EVCIERRE-01):
     * {@code CHALLENGE_COMPLETED}/{@code CHALLENGE_ABORTED} de
     * {@code challenges.events}, con {@code resources} ya calculados por el
     * Motor, y la baja de desafío {@code CHALLENGE_ARCHIVED} (T-32.1).
     * Filtra por productor porque Tema 05 comparte el topic.
     * Siempre confirma al terminar.
     * @param json texto JSON plano del mensaje
     * @param ack confirmación manual del offset
     */
    @KafkaListener(topics = "${app.kafka.topics.challenge-events}", groupId = "${spring.kafka.consumer.group-id}",
            containerFactory = "kafkaListenerContainerFactory")
    public void onChallengeClosureEvent(String json, Acknowledgment ack) {
        EventParser.ParsedEnvelope envelope = EventParser.parse(json);
        if (!CHALLENGE_ENGINE_PRODUCER.equals(envelope.producer())) {
            log.debug(message("event.producer-ignored", envelope.eventId(), envelope.producer()));
            ack.acknowledge();
            return;
        }
        logUnknownFields(envelope.eventId(), envelope.unknownFields());

        if (CHALLENGE_COMPLETED.equals(envelope.eventType())) {
            handleChallengeClosureCompleted(envelope);
        } else if (CHALLENGE_ABORTED.equals(envelope.eventType())) {
            handleChallengeClosureAborted(envelope);
        } else if (CHALLENGE_ARCHIVED.equals(envelope.eventType())) {
            handleChallengeArchived(envelope);
        } else if (CHALLENGE_PUBLISHED.equals(envelope.eventType())) {
            handleChallengePublished(envelope);
        } else if (CHALLENGE_RESULT_RECTIFIED.equals(envelope.eventType())) {
            handleChallengeResultRectified(envelope);
        } else {
            log.info(message("event.type-unknown", envelope.eventId(), envelope.eventType()));
        }
        ack.acknowledge();
    }

    private void handleChallengeResultRectified(EventParser.ParsedEnvelope envelope) {
        ChallengeResultRectifiedPayload payload;
        try {
            payload = eventMapper.convertValue(envelope.payload(), ChallengeResultRectifiedPayload.class);
        } catch (IllegalArgumentException ex) {
            throw new NonRetryableEventException(message(PAYLOAD_INVALID, envelope.eventId()), ex);
        }
        if (payload == null || !payload.isComplete()) {
            throw new NonRetryableEventException(message(PAYLOAD_INVALID, envelope.eventId()));
        }
        try {
            progressService.applyRectification(envelope.eventId(), payload);
        } catch (DuplicateEventException ex) {
            log.debug(message(EVENT_DUPLICATE, envelope.eventId()));
        }
        publishProgress(payload.courseId(), payload.userId());
    }

    private ChallengeClosurePayload parseClosurePayload(EventParser.ParsedEnvelope envelope) {
        ChallengeClosurePayload payload;
        try {
            payload = eventMapper.convertValue(envelope.payload(), ChallengeClosurePayload.class);
        } catch (IllegalArgumentException ex) {
            InvalidTimestampException ite = findInvalidTimestampException(ex);
            if (ite != null) {
                throw new NonRetryableEventException(
                        message(TIMESTAMP_INVALID, ite.getField(), ite.getValue()), ex);
            }
            throw new NonRetryableEventException(message(PAYLOAD_INVALID, envelope.eventId()), ex);
        }
        if (payload == null || !payload.isComplete()) {
            throw new NonRetryableEventException(message(PAYLOAD_INVALID, envelope.eventId()));
        }
        logUnknownFields(envelope.eventId(), payload.allUnknownFieldNames());
        return payload;
    }

    private void handleChallengeClosureCompleted(EventParser.ParsedEnvelope envelope) {
        ChallengeClosurePayload payload = parseClosurePayload(envelope);
        if (payload.result().status() == null) {
            throw new NonRetryableEventException(message(PAYLOAD_INVALID, envelope.eventId()));
        }
        boolean passed = AttemptStatus.APPROVED.equals(payload.result().status());
        // resources.addLive/subtractLive son de Accounting, incluido el histórico "nunca
        // perdió una vida" (agent.md §3.1b): Roadmap no los procesa, igual que coins/activeItem.
        ChallengeResult result = new ChallengeResult(
                payload.courseId(),
                payload.userId(),
                payload.challengeId(),
                payload.resources().xp(),
                false,
                passed,
                payload.nodeId(),
                closureScore(envelope.eventId(), payload.result()),
                payload.result().attemptNumber(),
                payload.attemptId(),
                payload.result().status().name(),
                payload.result().requiredMinimumsMet(),
                payload.result().maxScore(),
                Boolean.TRUE.equals(payload.ideTutorial())
        );
        try {
            progressService.recordResult(envelope.eventId(), result, payload.resources().bonusXp());
        } catch (DuplicateEventException ex) {
            log.debug(message(EVENT_DUPLICATE, envelope.eventId()));
        }
        recordRecoveryUse(envelope.eventId(), payload);
        publishProgress(payload.courseId(), payload.userId());
    }

    /**
     * Avisa por SSE que el XP o las vidas del alumno cambiaron. Sin stream (tests) no hace nada.
     * @param courseCohortId cohorte
     * @param studentId alumno
     */
    private void publishProgress(UUID courseCohortId, UUID studentId) {
        if (progressStream != null) {
            Map<String, Object> payload = new java.util.HashMap<>();
            payload.put("student_id", studentId);
            progressStream.publish(courseCohortId, CourseEventSink.PROGRESS_CHANGED, payload);
        }
    }

    private Integer closureScore(UUID eventId, ChallengeClosurePayload.Result result) {
        if (result.maxScore() == null) {
            return scoreInRange(eventId, result.score());
        }
        if (result.maxScore() <= 0 || result.score() != null
                && (result.score() < 0 || result.score() > result.maxScore())) {
            throw new NonRetryableEventException(message(PAYLOAD_INVALID, eventId));
        }
        return result.score();
    }

    /**
     * Nota del intento si está entre 0 y 100 (T-45.11). Fuera de rango se
     * descarta con un warn: el XP y el completado se registran igual.
     * @param eventId evento del Motor
     * @param score nota informada
     * @return la nota, o null si falta o está fuera de rango
     */
    private Integer scoreInRange(UUID eventId, Integer score) {
        if (score != null && (score < 0 || score > MAX_SCORE)) {
            log.warn(message("event.score-out-of-range", eventId, score));
            return null;
        }
        return score;
    }

    private void handleChallengeClosureAborted(EventParser.ParsedEnvelope envelope) {
        ChallengeClosurePayload payload = parseClosurePayload(envelope);
        log.info(message("event.challenge-aborted", envelope.eventId(), payload.result().closureReason()));
        recordRecoveryUse(envelope.eventId(), payload);
    }

    /**
     * Rota el desafío del nodo de recuperación cuando el intento cerrado era LIVES.
     * @param eventId evento del envelope
     * @param payload cierre del Motor
     */
    private void recordRecoveryUse(UUID eventId, ChallengeClosurePayload payload) {
        if (recoveryRotation != null) {
            recoveryRotation.recordClosure(eventId, payload);
        }
    }

    /**
     * Marca «desafío no disponible» los nodos del desafío archivado (T-32.1, HU-01 CA8).
     * Sin tocar el progreso; el repetido no marca dos veces porque los ya marcados no cambian.
     * @param envelope evento {@code CHALLENGE_ARCHIVED} del Motor
     */
    private void handleChallengeArchived(EventParser.ParsedEnvelope envelope) {
        ChallengeArchivedPayload payload;
        try {
            payload = eventMapper.convertValue(envelope.payload(), ChallengeArchivedPayload.class);
        } catch (IllegalArgumentException ex) {
            throw new NonRetryableEventException(message(PAYLOAD_INVALID, envelope.eventId()), ex);
        }
        if (payload == null || !payload.isComplete()) {
            throw new NonRetryableEventException(message(PAYLOAD_INVALID, envelope.eventId()));
        }
        logUnknownFields(envelope.eventId(), payload.unknownFields().keySet());
        if (graphService == null) {
            // Solo pasa con el constructor de conveniencia de tests: Spring siempre inyecta el grafo.
            throw new IllegalStateException("Listener sin GraphService: no puede procesar CHALLENGE_ARCHIVED");
        }
        int marked = graphService.markChallengeUnavailable(payload.challengeId(), payload.performedByUserId());
        log.info(message("event.challenge-archived", envelope.eventId(), payload.challengeId(), marked));
    }

    /**
     * Marca como publicados los nodos del desafío que el Motor publicó (challenge_published).
     * El repetido no cambia nada: los nodos ya publicados no se tocan.
     * @param envelope evento {@code CHALLENGE_PUBLISHED} del Motor
     */
    private void handleChallengePublished(EventParser.ParsedEnvelope envelope) {
        ChallengePublishedPayload payload;
        try {
            payload = eventMapper.convertValue(envelope.payload(), ChallengePublishedPayload.class);
        } catch (IllegalArgumentException ex) {
            throw new NonRetryableEventException(message(PAYLOAD_INVALID, envelope.eventId()), ex);
        }
        if (payload == null || !payload.isComplete()) {
            throw new NonRetryableEventException(message(PAYLOAD_INVALID, envelope.eventId()));
        }
        logUnknownFields(envelope.eventId(), payload.unknownFields().keySet());
        if (challengePublication == null) {
            // Solo pasa con los constructores de conveniencia de tests: Spring siempre lo inyecta.
            throw new IllegalStateException("Listener sin ChallengePublicationService: no puede procesar "
                    + CHALLENGE_PUBLISHED);
        }
        int marked = challengePublication.markPublished(payload.challengeId());
        log.info(message("event.challenge-published", envelope.eventId(), payload.challengeId(), marked));
    }

    private void logUnknownFields(UUID eventId, Set<String> unknownFields) {
        if (unknownFields != null) {
            for (String field : unknownFields) {
                log.warn(message("event.unknown-field", eventId, field));
            }
        }
    }

    private InvalidTimestampException findInvalidTimestampException(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof InvalidTimestampException ite) {
                return ite;
            }
            current = current.getCause();
        }
        return null;
    }

    private String message(String code, Object... args) {
        return messages.getMessage("error." + code, args, Locale.getDefault());
    }
}
