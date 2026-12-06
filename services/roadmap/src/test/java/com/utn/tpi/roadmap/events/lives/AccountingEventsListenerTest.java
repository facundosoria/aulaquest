package com.utn.tpi.roadmap.events.lives;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.services.BadgeEvaluator;
import com.utn.tpi.roadmap.services.RecoveryPendingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Consumidor de movimientos de vidas de Accounting (topic {@code accounting.events}):
 * sobre en snake_case con {@code event_version}, payload camelCase de hoy y
 * snake_case del seam de transición, tipos ajenos e ilegibles ignorados, y
 * confirmación del offset siempre.
 */
@ExtendWith(MockitoExtension.class)
class AccountingEventsListenerTest {

    /** Proyección de recovery_pending, simulada. */
    @Mock
    private RecoveryPendingService recoveryPendingService;

    /** Recovery badge evaluator. */
    @Mock
    private BadgeEvaluator badgeEvaluator;

    /** Respuestas a una reversión, simuladas. */
    @Mock
    private LiquidationReversalHandler liquidationReversals;

    /** Confirmación manual simulada. */
    private Acknowledgment ack;

    /** Listener bajo prueba. */
    private AccountingEventsListener listener;

    private final UUID courseId = UUID.randomUUID();

    private final UUID studentId = UUID.randomUUID();

    /**
     * Arma el listener con el mapper real.
     */
    @BeforeEach
    void setUp() {
        ack = mock(Acknowledgment.class);
        listener = new AccountingEventsListener(recoveryPendingService, badgeEvaluator, new ObjectMapper(),
                liquidationReversals);
    }

    /**
     * Arma un sobre snake_case canónico (contratos-kafka v8) con el payload dado.
     * @param eventType tipo del evento
     * @param payloadJson payload ya serializado
     * @return el JSON del mensaje
     */
    private static String envelope(String eventType, String payloadJson) {
        return "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"" + eventType + "\","
                + "\"event_version\":1,\"timestamp\":\"2026-10-12T12:00:00Z\","
                + "\"producer\":\"tema-08-accounting\",\"payload\":" + payloadJson + "}";
    }

    /**
     * Un {@code LIFE_CREDITED} con payload camelCase (wire actual) se proyecta
     * y se confirma.
     */
    @Test
    void lifeCreditedWithCamelPayloadIsProjected() {
        String payload = "{\"studentId\":\"" + studentId + "\",\"courseId\":\"" + courseId + "\","
                + "\"currentLives\":1,\"movementType\":\"CREDIT\",\"livesAwarded\":1,"
                + "\"sourceReferenceId\":\"" + UUID.randomUUID() + "\"}";

        listener.onMessage(envelope("LIFE_CREDITED", payload), ack);

        verify(recoveryPendingService).applyLifeMovement(courseId, studentId);
        verify(ack).acknowledge();
    }

    /**
     * Un {@code LIFE_DEBITED} con payload snake_case (wire futuro, alias) se
     * proyecta igual: es el seam de transición de tpi-accounting#227.
     */
    @Test
    void lifeDebitedWithSnakePayloadIsProjected() {
        String payload = "{\"student_id\":\"" + studentId + "\",\"course_id\":\"" + courseId + "\","
                + "\"current_lives\":0,\"movement_type\":\"DEBIT\",\"quantity\":1,"
                + "\"source_reference_id\":\"" + UUID.randomUUID() + "\"}";

        listener.onMessage(envelope("LIFE_DEBITED", payload), ack);

        verify(recoveryPendingService).applyLifeMovement(courseId, studentId);
        verify(ack).acknowledge();
    }

    /** Una respuesta de reversión va al handler y se confirma. */
    @Test
    void reversalAnswerGoesToItsHandler() {
        when(liquidationReversals.handles("LIQUIDATION_REVERSED")).thenReturn(true);

        listener.onMessage(envelope("LIQUIDATION_REVERSED", "{}"), ack);

        verify(liquidationReversals).apply(any());
        verifyNoInteractions(recoveryPendingService);
        verify(ack).acknowledge();
    }

    /** Una reversión que no se pudo aplicar sube a la DLT: no se confirma. */
    @Test
    void reversalThatCannotBeAppliedIsNotAcknowledged() {
        when(liquidationReversals.handles("LIQUIDATION_REVERSED")).thenReturn(true);
        doThrow(new NonRetryableEventException("sin cierre")).when(liquidationReversals).apply(any());
        String event = envelope("LIQUIDATION_REVERSED", "{}");

        assertThrows(NonRetryableEventException.class, () -> listener.onMessage(event, ack));

        verify(ack, never()).acknowledge();
    }

    /**
     * Un {@code eventType} ajeno no toca el servicio y se confirma igual.
     */
    @Test
    void unknownEventTypeIsIgnored() {
        listener.onMessage(envelope("LIVES_EXHAUSTED", "{\"studentId\":\"" + studentId + "\"}"), ack);

        verifyNoInteractions(recoveryPendingService, badgeEvaluator);
        verify(ack).acknowledge();
    }

    /**
     * El sobre ilegible no lanza: se confirma para no trabar la partición.
     */
    @Test
    void malformedEnvelopeIsAcknowledged() {
        assertDoesNotThrow(() -> listener.onMessage("{no es json", ack));

        verifyNoInteractions(recoveryPendingService);
        verify(ack).acknowledge();
    }

    /**
     * Un payload sin alumno o sin curso no proyecta nada y se confirma.
     */
    @Test
    void payloadWithoutStudentOrCourseIsAcknowledged() {
        assertDoesNotThrow(() -> listener.onMessage(envelope("LIFE_CREDITED", "{}"), ack));

        verifyNoInteractions(recoveryPendingService);
        verify(ack).acknowledge();
    }

    /**
     * Reprocesar el mismo movimiento vuelve a llamar al servicio (idempotente
     * por diseño) y confirma: un duplicado no rompe el consumo.
     */
    @Test
    void duplicateIsReprocessedAndAcknowledged() {
        String message = envelope("LIFE_CREDITED",
                "{\"studentId\":\"" + studentId + "\",\"courseId\":\"" + courseId + "\"}");

        listener.onMessage(message, ack);
        listener.onMessage(message, ack);

        verify(recoveryPendingService, times(2)).applyLifeMovement(courseId, studentId);
        verify(ack, times(2)).acknowledge();
    }

    /**
     * Un fallo inesperado del servicio (BD caída) no se traga: sube al error
     * handler sin confirmar el offset, para que se reintente.
     */
    @Test
    void unexpectedServiceFailureIsNotAcknowledged() {
        doThrow(new IllegalStateException("db down"))
                .when(recoveryPendingService).applyLifeMovement(courseId, studentId);
        String message = envelope("LIFE_CREDITED",
                "{\"studentId\":\"" + studentId + "\",\"courseId\":\"" + courseId + "\"}");

        assertThrows(IllegalStateException.class, () -> listener.onMessage(message, ack));

        verify(ack, never()).acknowledge();
    }

    /** Legacy payload aliases also preserve the recovery reason. */
    @Test
    void legacyRecoveryCreditAwardsBadge() {
        String payload = "{\"studentId\":\"" + studentId + "\",\"courseId\":\"" + courseId
                + "\",\"movementType\":\"CHALLENGE_RECOVERY_CREDIT\"}";

        listener.onMessage(envelope("LIFE_CREDITED", payload), ack);

        verify(badgeEvaluator).awardLifeRecovered(courseId, studentId);
        verify(ack).acknowledge();
    }

    /** Recovery credits award the badge for the account identified by the snake_case wire. */
    @Test
    void recoveryCreditAwardsBadge() {
        listener.onMessage(recoveryEvent("LIFE_CREDITED", "CHALLENGE_RECOVERY_CREDIT"), ack);

        verify(recoveryPendingService).applyLifeMovement(courseId, studentId);
        verify(badgeEvaluator).awardLifeRecovered(courseId, studentId);
        verify(ack).acknowledge();
    }

    /**
     * Other credits and debits project recovery without awarding the badge.
     * @param eventType Accounting event type
     * @param movementType ledger movement reason
     */
    @ParameterizedTest
    @CsvSource({
            "LIFE_CREDITED,LIFE_PURCHASE_CREDIT",
            "LIFE_CREDITED,INITIAL_CREDIT",
            "LIFE_CREDITED,UNKNOWN_CREDIT",
            "LIFE_DEBITED,CHALLENGE_DEDUCT",
            "LIFE_DEBITED,CHALLENGE_RECOVERY_CREDIT"
    })
    void unrelatedMovementsDoNotAwardBadge(String eventType, String movementType) {
        listener.onMessage(recoveryEvent(eventType, movementType), ack);

        verify(recoveryPendingService).applyLifeMovement(courseId, studentId);
        verifyNoInteractions(badgeEvaluator);
        verify(ack).acknowledge();
    }

    /** Older events without movement_type remain valid only for the existing projection. */
    @Test
    void missingMovementTypeDoesNotAwardBadge() {
        listener.onMessage(envelope("LIFE_CREDITED",
                "{\"student_id\":\"" + studentId + "\",\"course_id\":\"" + courseId + "\"}"), ack);

        verify(recoveryPendingService).applyLifeMovement(courseId, studentId);
        verifyNoInteractions(badgeEvaluator);
        verify(ack).acknowledge();
    }

    /** A failed award must be retried rather than acknowledging and losing the recovery event. */
    @Test
    void badgeFailureIsNotAcknowledged() {
        doThrow(new IllegalStateException("db down"))
                .when(badgeEvaluator).awardLifeRecovered(courseId, studentId);

        assertThrows(IllegalStateException.class,
                () -> listener.onMessage(recoveryEvent("LIFE_CREDITED", "CHALLENGE_RECOVERY_CREDIT"), ack));

        verify(ack, never()).acknowledge();
    }

    /** Repeated recovery notifications rely on the evaluator's idempotent transaction. */
    @Test
    void duplicateRecoveryIsReprocessed() {
        String message = recoveryEvent("LIFE_CREDITED", "CHALLENGE_RECOVERY_CREDIT");
        listener.onMessage(message, ack);
        listener.onMessage(message, ack);

        verify(badgeEvaluator, times(2)).awardLifeRecovered(courseId, studentId);
        verify(ack, times(2)).acknowledge();
    }

    /**
     * Builds a notification using Accounting's current payload contract.
     * @param eventType Accounting event type
     * @param movementType ledger movement reason
     * @return serialized event
     */
    private String recoveryEvent(String eventType, String movementType) {
        return envelope(eventType, "{\"student_id\":\"" + studentId + "\",\"course_id\":\"" + courseId
                + "\",\"movement_type\":\"" + movementType + "\"}");
    }
}
