package com.utn.tpi.roadmap.events.market;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.services.ChestXpCreditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.kafka.support.Acknowledgment;

import java.util.UUID;

import static com.utn.tpi.roadmap.support.ChestXpFixtures.CHEST_XP_CREDIT;
import static com.utn.tpi.roadmap.support.ChestXpFixtures.creditEvent;
import static com.utn.tpi.roadmap.support.ChestXpFixtures.creditPayloadJson;
import static com.utn.tpi.roadmap.support.ChestXpFixtures.envelope;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * #476: de {@code market.events} Roadmap solo acredita {@code CHEST_XP_CREDIT}.
 * Un pedido de XP que no se puede asentar nunca se confirma: Mercado ya cobró el
 * cofre y no hay respuesta, así que va a la DLT o se reintenta.
 */
@ExtendWith(MockitoExtension.class)
class MarketEventsListenerTest {

    @Mock
    private ChestXpCreditService chestXpCredits;

    private Acknowledgment ack;

    private MarketEventsListener listener;

    private final UUID eventId = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final UUID course = UUID.randomUUID();

    private final String orderId = UUID.randomUUID().toString();

    @BeforeEach
    void setUp() {
        ack = mock(Acknowledgment.class);
        StaticMessageSource messages = new StaticMessageSource();
        messages.setUseCodeAsDefaultMessage(true);
        listener = new MarketEventsListener(chestXpCredits, new ObjectMapper(), messages);
    }

    private String creditWithAmount(String amountLiteral) {
        return envelope(eventId, CHEST_XP_CREDIT, creditPayloadJson(student, course, orderId, amountLiteral));
    }

    private void assertGoesToTheDlt(String json) {
        assertThrows(NonRetryableEventException.class, () -> listener.onMessage(json, ack));
        verifyNoInteractions(chestXpCredits);
        verify(ack, never()).acknowledge();
    }

    @Nested
    @DisplayName("CHEST_XP_CREDIT válido")
    class ValidCredit {

        @Test
        @DisplayName("pasa al servicio el event_id y el payload tipado, y confirma el offset")
        void creditsThePrizeAndAcknowledges() {
            when(chestXpCredits.credit(eq(eventId), any())).thenReturn(true);

            listener.onMessage(creditEvent(eventId, student, course, orderId, 150L), ack);

            ArgumentCaptor<ChestXpCreditPayload> payload = ArgumentCaptor.forClass(ChestXpCreditPayload.class);
            verify(chestXpCredits).credit(eq(eventId), payload.capture());
            assertEquals(new ChestXpCreditPayload(student, course, orderId, 150L), payload.getValue());
            verify(ack).acknowledge();
        }

        @Test
        @DisplayName("un duplicado que el servicio descarta también confirma el offset")
        void aDuplicateIsAcknowledged() {
            when(chestXpCredits.credit(eq(eventId), any())).thenReturn(false);

            listener.onMessage(creditEvent(eventId, student, course, orderId, 150L), ack);

            verify(ack).acknowledge();
        }

        @Test
        @DisplayName("ignora campos que Mercado agregue al payload")
        void unknownPayloadFieldsAreIgnored() {
            String payload = "{\"student_id\":\"" + student + "\",\"course_id\":\"" + course + "\","
                    + "\"order_id\":\"" + orderId + "\",\"amount\":10,\"chest_id\":\"gold\"}";

            listener.onMessage(envelope(eventId, CHEST_XP_CREDIT, payload), ack);

            verify(chestXpCredits).credit(eventId, new ChestXpCreditPayload(student, course, orderId, 10L));
        }

        @Test
        @DisplayName("acepta un order_id numérico de 36 caracteres justos")
        void acceptsAnOrderIdAtTheLengthLimit() {
            String longOrder = "1".repeat(ChestXpCreditPayload.MAX_ORDER_ID_LENGTH);

            listener.onMessage(creditEvent(eventId, student, course, longOrder, 1L), ack);

            verify(chestXpCredits).credit(eventId, new ChestXpCreditPayload(student, course, longOrder, 1L));
        }
    }

    @Nested
    @DisplayName("productor del sobre")
    class Producer {

        @ParameterizedTest(name = "producer \"{0}\" se confirma sin acreditar")
        @ValueSource(strings = {"tema-03-challenges-service", "accounting-service", "Market-Service",
                "market-service ", "tema-10-roadmap-service"})
        @DisplayName("un CHEST_XP_CREDIT de otro emisor se confirma sin acreditar XP")
        void aCreditFromAnotherProducerIsIgnored(String producer) {
            String json = envelope(eventId, CHEST_XP_CREDIT, producer,
                    creditPayloadJson(student, course, orderId, "150"));

            listener.onMessage(json, ack);

            verifyNoInteractions(chestXpCredits);
            verify(ack).acknowledge();
        }

        @Test
        @DisplayName("el filtro va antes del payload: un pedido inválido de otro emisor no va a la DLT")
        void theProducerIsCheckedBeforeThePayload() {
            String json = envelope(eventId, CHEST_XP_CREDIT, "accounting-service",
                    creditPayloadJson(student, course, orderId, "0"));

            listener.onMessage(json, ack);

            verifyNoInteractions(chestXpCredits);
            verify(ack).acknowledge();
        }

        @Test
        @DisplayName("un sobre sin producer va a la DLT")
        void anEnvelopeWithoutProducerGoesToTheDlt() {
            String json = envelope(eventId, CHEST_XP_CREDIT, "",
                    creditPayloadJson(student, course, orderId, "150"));

            assertGoesToTheDlt(json);
        }
    }

    @Nested
    @DisplayName("otros tipos de market.events")
    class OtherMarketEvents {

        @ParameterizedTest(name = "{0} se confirma sin efecto")
        @ValueSource(strings = {"ITEM_CONFIRMED", "PURCHASE_CONFIRMED", "TRADE_ITEM_PUBLISHED",
                "AUCTION_CLOSED", "CHEST_REWARD_CREDIT", "COLLECTIVE_GOAL_REACHED"})
        @DisplayName("se ignoran y confirman el offset")
        void otherTypesAreAcknowledgedWithoutEffect(String eventType) {
            listener.onMessage(envelope(eventId, eventType, "{\"anything\": true}"), ack);

            verifyNoInteractions(chestXpCredits);
            verify(ack).acknowledge();
        }
    }

    @Nested
    @DisplayName("pedido de XP inválido")
    class InvalidCredit {

        @ParameterizedTest(name = "amount {0}")
        @ValueSource(strings = {"0", "-5", "1000001", "\"150\"", "150.5", "null"})
        @DisplayName("un XP fuera de 1 a un millón o mal tipado va a la DLT")
        void anInvalidAmountGoesToTheDlt(String amountLiteral) {
            assertGoesToTheDlt(creditWithAmount(amountLiteral));
        }

        @Test
        @DisplayName("un student_id que no es UUID va a la DLT")
        void aMalformedStudentGoesToTheDlt() {
            String payload = "{\"student_id\":\"alumno-7\",\"course_id\":\"" + course + "\","
                    + "\"order_id\":\"" + orderId + "\",\"amount\":10}";
            assertGoesToTheDlt(envelope(eventId, CHEST_XP_CREDIT, payload));
        }

        @Test
        @DisplayName("un course_id que no es UUID va a la DLT")
        void aMalformedCourseGoesToTheDlt() {
            String payload = "{\"student_id\":\"" + student + "\",\"course_id\":\"42\","
                    + "\"order_id\":\"" + orderId + "\",\"amount\":10}";
            assertGoesToTheDlt(envelope(eventId, CHEST_XP_CREDIT, payload));
        }

        @Test
        @DisplayName("sin student_id va a la DLT")
        void aMissingStudentGoesToTheDlt() {
            String payload = "{\"course_id\":\"" + course + "\",\"order_id\":\"" + orderId + "\",\"amount\":10}";
            assertGoesToTheDlt(envelope(eventId, CHEST_XP_CREDIT, payload));
        }

        @Test
        @DisplayName("sin course_id va a la DLT")
        void aMissingCourseGoesToTheDlt() {
            String payload = "{\"student_id\":\"" + student + "\",\"order_id\":\"" + orderId + "\",\"amount\":10}";
            assertGoesToTheDlt(envelope(eventId, CHEST_XP_CREDIT, payload));
        }

        @ParameterizedTest(name = "order_id \"{0}\"")
        @ValueSource(strings = {"", "   ", "1234567890123456789012345678901234567"})
        @DisplayName("un order_id vacío o de más de 36 caracteres va a la DLT")
        void anInvalidOrderGoesToTheDlt(String order) {
            assertGoesToTheDlt(envelope(eventId, CHEST_XP_CREDIT,
                    creditPayloadJson(student, course, order, "10")));
        }

        @Test
        @DisplayName("un payload que no es un objeto va a la DLT")
        void aNonObjectPayloadGoesToTheDlt() {
            assertGoesToTheDlt(envelope(eventId, CHEST_XP_CREDIT, "[1, 2, 3]"));
        }

        @Test
        @DisplayName("un sobre ilegible va a la DLT")
        void anUnreadableEnvelopeGoesToTheDlt() {
            assertGoesToTheDlt("{no es json");
        }
    }

    @Nested
    @DisplayName("errores del servicio")
    class ServiceErrors {

        @Test
        @DisplayName("un alumno sin matrícula sube sin confirmar, para la DLT")
        void aMissingEnrollmentIsNotAcknowledged() {
            when(chestXpCredits.credit(eq(eventId), any()))
                    .thenThrow(new NonRetryableEventException("sin matrícula"));

            assertThrows(NonRetryableEventException.class,
                    () -> listener.onMessage(creditEvent(eventId, student, course, orderId, 150L), ack));
            verify(ack, never()).acknowledge();
        }

        @Test
        @DisplayName("una base caída sube sin confirmar, para reintentarlo")
        void aTransientFailureIsNotAcknowledged() {
            when(chestXpCredits.credit(eq(eventId), any()))
                    .thenThrow(new DataAccessResourceFailureException("base caída"));

            assertThrows(DataAccessResourceFailureException.class,
                    () -> listener.onMessage(creditEvent(eventId, student, course, orderId, 150L), ack));
            verify(ack, never()).acknowledge();
        }
    }
}
