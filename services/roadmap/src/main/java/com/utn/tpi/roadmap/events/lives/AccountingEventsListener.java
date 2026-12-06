package com.utn.tpi.roadmap.events.lives;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.events.EventParser;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.services.BadgeEvaluator;
import com.utn.tpi.roadmap.services.RecoveryPendingService;
import com.utn.tpi.roadmap.services.recovery.CourseEventSink;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Consume los movimientos de vidas que publica Accounting en
 * {@code accounting.events} (contratos-kafka v8, sobre en snake_case con
 * {@code event_version: 1}) y proyecta {@code recovery_pending} en
 * {@code student_course}. Solo actúa sobre {@code LIFE_CREDITED} y
 * {@code LIFE_DEBITED}; cualquier otro {@code eventType} se ignora.
 * Recovery challenge credits also award {@code LIFE_RECOVERED}.
 * Las respuestas a una reversión van a {@link LiquidationReversalHandler}.
 *
 * <p>La proyección es informativa: no decide el Gate ni la elegibilidad
 * (el Gate sigue leyendo Accounting). Si Accounting no responde al proyectar,
 * {@link RecoveryPendingService} conserva el valor previo.
 *
 * <p><b>Offset:</b> lo que este listener no puede procesar —sobre o payload
 * ilegible, tipo ajeno— se confirma tras registrarlo, para no trabar la
 * partición por un topic ajeno. Un fallo inesperado del servicio (por ejemplo,
 * la BD caída al proyectar) <b>no</b> se confirma: sube al error handler de
 * Kafka, se reintenta y, si persiste, va a la DLT, para no perder la
 * proyección. Una respuesta de reversión que no se puede aplicar tampoco se
 * confirma: perderla dejaría XP de más, así que va a la DLT sin reintentos.
 *
 * <p>Con {@code app.kafka.enabled=false} (tests) no hay bean: se instancia a mano.
 */
@Component
@Slf4j
@ConditionalOnProperty(prefix = "app.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
@SuppressWarnings("PMD.CommentSize")
public class AccountingEventsListener {

    /** Movimiento de vidas: Accounting acredita una vida. */
    private static final String LIFE_CREDITED = "LIFE_CREDITED";

    /** Movimiento de vidas: Accounting descuenta una vida. */
    private static final String LIFE_DEBITED = "LIFE_DEBITED";

    /** Recovery credits are the only movements that award LIFE_RECOVERED. */
    private static final String CHALLENGE_RECOVERY_CREDIT = "CHALLENGE_RECOVERY_CREDIT";

    /** Log de lo que se descarta y se confirma. */
    private static final String DISCARDED = "Evento de Accounting descartado sin efecto (se confirma el offset): {}";

    /** Awards recovery badges using the enrollment lock and badge uniqueness constraint. */
    private final BadgeEvaluator badgeEvaluator;

    /** Proyecta el estado de recuperación sobre la matrícula. */
    private final RecoveryPendingService recoveryPendingService;

    /** Mapper de la aplicación para tipar el payload por {@code eventType}. */
    private final ObjectMapper objectMapper;

    /** Aplica las respuestas de Accounting a un pedido de reversión. */
    private final LiquidationReversalHandler liquidationReversals;

    /** SSE de progreso; ausente en tests que no lo ejercitan. */
    @Autowired(required = false)
    private CourseEventSink progressStream;

    /**
     * Construye el listener.
     * @param recoveryService servicio de proyección
     * @param evaluator recovery badge evaluator
     * @param mapper mapper base de la aplicación
     * @param reversalHandler respuestas a un pedido de reversión
     */
    public AccountingEventsListener(RecoveryPendingService recoveryService, BadgeEvaluator evaluator,
                                    ObjectMapper mapper, LiquidationReversalHandler reversalHandler) {
        this.badgeEvaluator = evaluator;
        this.recoveryPendingService = recoveryService;
        this.objectMapper = mapper;
        this.liquidationReversals = reversalHandler;
    }

    /**
     * Procesa un mensaje del topic de Accounting.
     * @param json texto JSON plano del mensaje
     * @param ack confirmación manual del offset
     */
    @KafkaListener(topics = "${app.kafka.topics.accounting}",
            groupId = "${spring.kafka.consumer.group-id}",
            containerFactory = "kafkaListenerContainerFactory")
    public void onMessage(String json, Acknowledgment ack) {
        EventParser.ParsedEnvelope envelope;
        try {
            envelope = EventParser.parse(json);
        } catch (NonRetryableEventException ex) {
            log.warn(DISCARDED, ex.getMessage());
            ack.acknowledge();
            return;
        }
        if (liquidationReversals.handles(envelope.eventType())) {
            liquidationReversals.apply(envelope);
        } else {
            processLifeEvent(envelope);
        }
        ack.acknowledge();
    }

    private void processLifeEvent(EventParser.ParsedEnvelope envelope) {
        try {
            if (LIFE_CREDITED.equals(envelope.eventType()) || LIFE_DEBITED.equals(envelope.eventType())) {
                applyLifeMovement(envelope);
            } else {
                log.debug("Evento {} ignorado: eventType {} no es LIFE_CREDITED/LIFE_DEBITED",
                        envelope.eventId(), envelope.eventType());
            }
        } catch (NonRetryableEventException | IllegalArgumentException ex) {
            log.warn(DISCARDED, ex.getMessage());
        }
    }

    private void applyLifeMovement(EventParser.ParsedEnvelope envelope) {
        LifeMovementPayload payload;
        try {
            payload = objectMapper.convertValue(envelope.payload(), LifeMovementPayload.class);
        } catch (IllegalArgumentException ex) {
            throw new NonRetryableEventException("Payload " + envelope.eventType() + " " + envelope.eventId()
                    + " ilegible", ex);
        }
        if (payload == null || !payload.isComplete()) {
            throw new NonRetryableEventException(
                    "Payload " + envelope.eventType() + " sin alumno o curso: " + envelope.eventId());
        }
        recoveryPendingService.applyLifeMovement(payload.courseId(), payload.studentId());
        if (progressStream != null) {
            progressStream.publish(payload.courseId(), CourseEventSink.PROGRESS_CHANGED,
                    java.util.Map.of("student_id", payload.studentId()));
        }
        if (LIFE_CREDITED.equals(envelope.eventType())
                && CHALLENGE_RECOVERY_CREDIT.equals(payload.movementType())) {
            badgeEvaluator.awardLifeRecovered(payload.courseId(), payload.studentId());
        }
    }
}
