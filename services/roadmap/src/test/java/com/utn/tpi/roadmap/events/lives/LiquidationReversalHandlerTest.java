package com.utn.tpi.roadmap.events.lives;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.events.EventParser;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.services.AttemptReversalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.MessageSource;

import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Qué respuestas de Accounting descuentan XP: la reversión aplicada y el
 * rechazo {@code NOTHING_TO_REVERSE}, ningún otro.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LiquidationReversalHandlerTest {

    /** Reversión aplicada. */
    private static final String REVERSED = "LIQUIDATION_REVERSED";

    /** Reversión rechazada. */
    private static final String REJECTED = "LIQUIDATION_REVERSAL_REJECTED";

    /** Descuento de XP simulado. */
    @Mock
    private AttemptReversalService reversals;

    /** Textos simulados. */
    @Mock
    private MessageSource messages;

    private final UUID eventId = UUID.randomUUID();

    private final UUID studentId = UUID.randomUUID();

    private final UUID courseId = UUID.randomUUID();

    private final UUID attemptId = UUID.randomUUID();

    /** Handler bajo prueba. */
    private LiquidationReversalHandler handler;

    /** Arma el handler con el mapper real. */
    @BeforeEach
    void setUp() {
        lenient().when(messages.getMessage(anyString(), any(), any(Locale.class))).thenReturn("log");
        handler = new LiquidationReversalHandler(reversals, new ObjectMapper(), messages);
    }

    private EventParser.ParsedEnvelope envelope(String eventType, String payloadJson) {
        return EventParser.parse("{\"event_id\":\"" + eventId + "\",\"event_type\":\"" + eventType + "\","
                + "\"event_version\":1,\"timestamp\":\"2026-11-01T12:00:00Z\","
                + "\"producer\":\"tema-08-accounting\",\"payload\":" + payloadJson + "}");
    }

    private String payload(String reason) {
        return "{\"correlation_id\":\"" + UUID.randomUUID() + "\",\"student_id\":\"" + studentId
                + "\",\"course_id\":\"" + courseId + "\",\"attempt_id\":\"" + attemptId
                + "\",\"reason\":\"" + reason + "\"}";
    }

    private void verifyReversed() {
        verify(reversals).reverse(eventId, new LiquidationReversalPayload(studentId, courseId, attemptId));
    }

    /** Tipos de evento que atiende. */
    @Nested
    class Handles {

        /** Atiende las dos respuestas a un pedido de reversión. */
        @Test
        void acceptsBothAnswers() {
            assertTrue(handler.handles(REVERSED));
            assertTrue(handler.handles(REJECTED));
        }

        /**
         * No atiende otros eventos del mismo topic.
         * @param eventType tipo ajeno
         */
        @ParameterizedTest
        @ValueSource(strings = {"LIFE_CREDITED", "LIQUIDATION_APPLIED", "LIQUIDATION_REJECTED"})
        void refusesAnyOtherEvent(String eventType) {
            assertFalse(handler.handles(eventType));
        }
    }

    /** Respuestas que descuentan la XP. */
    @Nested
    class Discounts {

        /** La reversión aplicada no trae motivo. */
        @Test
        void whenAccountingAppliedTheReversal() {
            handler.apply(envelope(REVERSED, "{\"student_id\":\"" + studentId + "\",\"course_id\":\"" + courseId
                    + "\",\"attempt_id\":\"" + attemptId + "\"}"));

            verifyReversed();
        }

        /** Sin monedas ni vidas que devolver, la reversión igual es válida. */
        @Test
        void whenThereWasNothingToReverse() {
            handler.apply(envelope(REJECTED, payload("NOTHING_TO_REVERSE")));

            verifyReversed();
        }

        /** Acepta el camelCase del record de Accounting. */
        @Test
        void withTheCamelCaseOfTheAccountingRecord() {
            handler.apply(envelope(REVERSED, "{\"studentId\":\"" + studentId + "\",\"courseId\":\"" + courseId
                    + "\",\"attemptId\":\"" + attemptId + "\"}"));

            verifyReversed();
        }
    }

    /** Respuestas que conservan la XP. */
    @Nested
    class KeepsTheXp {

        /**
         * Cualquier otro motivo del contrato deja todo como estaba.
         * @param reason motivo del rechazo
         */
        @ParameterizedTest
        @ValueSource(strings = {"REVERSAL_BLOCKED_BY_PENDING_HOLDS", "REVERSAL_DATA_MISMATCH",
            "ATTEMPT_NOT_SETTLED", "ATTEMPT_ALREADY_REVERSED", "REASON_REQUIRED", "REASON_TOO_LONG",
            "UNAUTHORIZED_ACTOR", "ACCOUNT_NOT_FOUND", "ACCOUNT_INACTIVE"})
        void whenAccountingRejectsForAnyOtherReason(String reason) {
            handler.apply(envelope(REJECTED, payload(reason)));

            verifyNoInteractions(reversals);
        }

        /** Un rechazo sin efecto no va a la DLT aunque sus campos sean inválidos. */
        @Test
        void whenARejectionCarriesInvalidIds() {
            handler.apply(envelope(REJECTED,
                    "{\"attempt_id\":\"no-es-un-uuid\",\"reason\":\"REVERSAL_DATA_MISMATCH\"}"));

            verifyNoInteractions(reversals);
        }

        /** Un rechazo sin motivo no se interpreta como {@code NOTHING_TO_REVERSE}. */
        @Test
        void whenARejectionHasNoReason() {
            handler.apply(envelope(REJECTED, "{\"attempt_id\":\"" + attemptId + "\"}"));

            verifyNoInteractions(reversals);
        }
    }

    /** Lo que no identifica el intento va a la DLT. */
    @Nested
    class Malformed {

        /** Un identificador que no es UUID no se puede procesar. */
        @Test
        void rejectsAnUnreadablePayload() {
            EventParser.ParsedEnvelope event = envelope(REVERSED, "{\"attempt_id\":\"no-es-un-uuid\"}");

            assertThrows(NonRetryableEventException.class, () -> handler.apply(event));
            verifyNoInteractions(reversals);
        }

        /** Sin alumno, curso o intento no se puede ubicar qué revertir. */
        @Test
        void rejectsAnIncompletePayload() {
            EventParser.ParsedEnvelope event = envelope(REVERSED, "{\"attempt_id\":\"" + attemptId + "\"}");

            assertThrows(NonRetryableEventException.class, () -> handler.apply(event));
            verifyNoInteractions(reversals);
        }
    }
}
