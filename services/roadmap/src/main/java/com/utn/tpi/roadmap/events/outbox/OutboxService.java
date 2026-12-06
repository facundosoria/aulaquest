package com.utn.tpi.roadmap.events.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.CorrelationContext;
import com.utn.tpi.roadmap.events.EventEnvelope;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Servicio para encolar eventos de negocio en la tabla de outbox (T-01.12.5).
 * Ejecuta con {@link Propagation#MANDATORY} para asegurar que los eventos
 * se persistan dentro de la misma transacción de la lógica de negocio.
 * Nunca toca Kafka directamente.
 */
@Service
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public class OutboxService {

    /** Tipo de evento para nodo completado. */
    public static final String NODE_COMPLETED = "NODE_COMPLETED";

    /** Tipo de evento para nodo desbloqueado. */
    public static final String NODE_UNLOCKED = "NODE_UNLOCKED";

    /** Tipo de evento para insignia otorgada (HU-21, T-21.2). */
    public static final String BADGE_AWARDED = "BADGE_AWARDED";

    /** Tipo de evento para cambio en disponibilidad de desafíos obligatorios (#252). */
    public static final String ROADMAP_MANDATORY_AVAILABILITY_CHANGED = "ROADMAP_MANDATORY_AVAILABILITY_CHANGED";

    /** Tipo de agregado para nodos del roadmap. */
    public static final String AGGREGATE_NODE = "NODE";

    /** Tipo de agregado para insignias (HU-21, T-21.2). */
    public static final String AGGREGATE_BADGE = "BADGE";

    /** Tipo de agregado para estudiantes (#252). */
    public static final String AGGREGATE_STUDENT = "STUDENT";

    /** Repositorio de eventos outbox. */
    private final OutboxEventRepository outboxEventRepository;

    /** Mapeador JSON de la aplicación. */
    private final ObjectMapper objectMapper;

    /** Identificador del productor en el bus (contratos-kafka v3, §2). */
    private final String producer;

    /**
     * Constructor con inyección de dependencias.
     *
     * @param repository repositorio de eventos outbox
     * @param mapper mapeador Jackson
     * @param producerId identificador del productor en el bus
     * (contratos-kafka v3, §2: {@code tema-XX-service-name}, no
     * {@code spring.application.name})
     */
    public OutboxService(
            OutboxEventRepository repository,
            ObjectMapper mapper,
            @Value("${app.kafka.producer:tema-10-roadmap-service}") String producerId
    ) {
        this.outboxEventRepository = repository;
        this.objectMapper = mapper;
        this.producer = producerId;
    }

    /**
     * Encola un nuevo evento en estado PENDING dentro de la transacción activa.
     *
     * @param eventType tipo de evento según el contrato del bus (p. ej. NODE_COMPLETED)
     * @param aggregateType tipo de agregado de dominio (p. ej. NODE)
     * @param aggregateId identificador del agregado (p. ej. nodeId)
     * @param courseCohortId identificador del curso / cohorte
     * @param studentId identificador del estudiante (usado como message_key)
     * @param payload cuerpo tipado del evento
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(
            String eventType,
            String aggregateType,
            UUID aggregateId,
            UUID courseCohortId,
            UUID studentId,
            Object payload
    ) {
        UUID eventId = UUID.randomUUID();
        UUID organizationId = OrganizationContext.requireCurrent();
        EventEnvelope<Object> envelope = new EventEnvelope<>(eventId, eventType, EventEnvelope.EVENT_VERSION,
                Instant.now(), producer, organizationId, payload);
        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Error al serializar el evento para outbox: " + eventType, e);
        }

        OutboxEventEntity entity = OutboxEventEntity.builder()
                .organizationId(organizationId)
                .traceparent(CorrelationContext.currentHeader(CorrelationContext.TRACEPARENT))
                .requestId(CorrelationContext.currentHeader(CorrelationContext.REQUEST_ID))
                .eventId(eventId)
                .eventType(eventType)
                .aggregateType(aggregateType)
                .aggregateId(aggregateId)
                .courseCohortId(courseCohortId)
                .messageKey(studentId.toString())
                .payload(payloadJson)
                .status(OutboxStatus.PENDING)
                .attempts(0)
                .build();

        outboxEventRepository.save(entity);
        log.debug("Evento encolado en outbox: eventId={}, eventType={}, aggregateId={}",
                eventId, eventType, aggregateId);
    }
}
