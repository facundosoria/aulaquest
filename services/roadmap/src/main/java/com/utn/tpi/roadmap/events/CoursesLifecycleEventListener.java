package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.utn.tpi.roadmap.services.CourseCohortSyncService;
import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.MessageSource;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Escucha el ciclo de vida de cohortes de Courses/Tema-02
 * ({@code courses.lifecycle}). Valida el envelope, rutea por
 * {@code eventType} y delega en {@link CourseCohortSyncService}. No maneja
 * {@code COURSE_COHORT_ACTIVATED} (Roadmap no reacciona a la activación)
 * ni asignación de profesores (Courses todavía no emite esos eventos).
 */
@Component
@Slf4j
@ConditionalOnProperty(prefix = "app.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
public class CoursesLifecycleEventListener {

    /** Alta de matrícula: el estudiante queda efectivamente admitido en la cohorte. */
    private static final String STUDENT_ENROLLED = "STUDENT_ENROLLED";

    /** Baja de matrícula. */
    private static final String STUDENT_UNENROLLED = "STUDENT_UNENROLLED";

    /** Archivado final de la cohorte. */
    private static final String COURSE_COHORT_ARCHIVED = "COURSE_COHORT_ARCHIVED";

    /** Clave de log para payload inválido o incompleto. */
    private static final String PAYLOAD_INVALID = "event.payload-invalid";

    /** Aplica la matrícula y el archivado sobre las tablas de Roadmap. */
    private final CourseCohortSyncService syncService;

    /** Mapper estricto específico para eventos (Decisión D-HU3-10). */
    private final ObjectMapper eventMapper;

    /** Textos de log externalizados ({@code agent.md} §3.7, RF-NFR-07). */
    private final MessageSource messages;

    /** Valida envelope y payload con Bean Validation. */
    private final Validator validator;

    /**
     * Construye el listener configurando un mapper estricto para eventos.
     * @param service aplica los eventos sobre las tablas de Roadmap
     * @param objectMapper mapper base de la aplicación (no se modifica globalmente)
     * @param messageSource fuente de mensajes para internacionalización
     * @param beanValidator validador de Bean Validation
     */
    public CoursesLifecycleEventListener(CourseCohortSyncService service, ObjectMapper objectMapper,
                                MessageSource messageSource, Validator beanValidator) {
        this.syncService = service;
        this.messages = messageSource;
        this.eventMapper = configureEventMapper(objectMapper);
        this.validator = beanValidator;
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
     * Procesa un mensaje del topic {@code app.kafka.topics.courses-lifecycle}
     * en texto plano (contratos-kafka v3, §7): lo malformado lanza
     * {@link NonRetryableEventException} y va a la DLT; el tipo ajeno se
     * ignora y se confirma. Siempre confirma al terminar.
     * @param json texto JSON plano del mensaje
     * @param ack confirmación manual del offset
     */
    @KafkaListener(topics = "${app.kafka.topics.courses-lifecycle}", groupId = "${spring.kafka.consumer.group-id}",
            containerFactory = "kafkaListenerContainerFactory")
    public void onMessage(String json, Acknowledgment ack) {
        EventParser.ParsedEnvelope envelope = EventParser.parse(json);
        logUnknownFields(envelope.eventId(), envelope.unknownFields());

        switch (envelope.eventType()) {
            case STUDENT_ENROLLED -> handleStudentEnrolled(envelope);
            case STUDENT_UNENROLLED -> handleStudentUnenrolled(envelope);
            case COURSE_COHORT_ARCHIVED -> handleCourseCohortArchived(envelope);
            default -> log.info(message("event.type-unknown", envelope.eventId(), envelope.eventType()));
        }
        ack.acknowledge();
    }

    private void handleStudentEnrolled(EventParser.ParsedEnvelope envelope) {
        StudentEnrolledPayload payload = convert(envelope, StudentEnrolledPayload.class);
        if (!payload.isComplete() || !validator.validate(payload).isEmpty()) {
            throw new NonRetryableEventException(message(PAYLOAD_INVALID, envelope.eventId()));
        }
        logUnknownFields(envelope.eventId(), payload.unknownFields().keySet());
        syncService.enrollStudent(payload.courseCohortId(), payload.studentId(), envelope.timestamp());
        log.info(message("event.courses-lifecycle.student-enrolled", envelope.eventId(), payload.studentId()));
    }

    private void handleStudentUnenrolled(EventParser.ParsedEnvelope envelope) {
        StudentUnenrolledPayload payload = convert(envelope, StudentUnenrolledPayload.class);
        if (!payload.isComplete() || !validator.validate(payload).isEmpty()) {
            throw new NonRetryableEventException(message(PAYLOAD_INVALID, envelope.eventId()));
        }
        logUnknownFields(envelope.eventId(), payload.unknownFields().keySet());
        syncService.unenrollStudent(payload.courseCohortId(), payload.studentId(), envelope.timestamp());
        log.info(message("event.courses-lifecycle.student-unenrolled", envelope.eventId(), payload.studentId()));
    }

    private void handleCourseCohortArchived(EventParser.ParsedEnvelope envelope) {
        CourseCohortArchivedPayload payload = convert(envelope, CourseCohortArchivedPayload.class);
        if (!payload.isComplete() || !validator.validate(payload).isEmpty()) {
            throw new NonRetryableEventException(message(PAYLOAD_INVALID, envelope.eventId()));
        }
        logUnknownFields(envelope.eventId(), payload.unknownFields().keySet());
        syncService.archiveCohort(payload.courseCohortId());
        log.info(message("event.courses-lifecycle.cohort-archived", envelope.eventId(), payload.courseCohortId()));
    }

    private <T> T convert(EventParser.ParsedEnvelope envelope, Class<T> payloadType) {
        try {
            return eventMapper.convertValue(envelope.payload(), payloadType);
        } catch (IllegalArgumentException ex) {
            InvalidTimestampException ite = findInvalidTimestampException(ex);
            if (ite != null) {
                throw new NonRetryableEventException(
                        message("event.timestamp-invalid", ite.getField(), ite.getValue()), ex);
            }
            throw new NonRetryableEventException(message(PAYLOAD_INVALID, envelope.eventId()), ex);
        }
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
