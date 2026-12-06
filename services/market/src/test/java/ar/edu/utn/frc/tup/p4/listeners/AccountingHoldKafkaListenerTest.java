package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemRevokeFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemRevokedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.LifeCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.LifePurchaseRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.CollectivePurchaseEventDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.models.enums.LifeMovementType;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.annotation.KafkaListener;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Unit test for {@link AccountingHoldKafkaListener} (US-138 T07, design KD8;
 * US-6268 T04; US-5193 T03, US-5193 T06), with the real {@link SagaEventParser}.
 * A malformed payload propagates {@link MalformedEventException}, which
 * {@code KafkaConfig} registers as non-retryable: straight to the DLT.
 * Self-published commands (producer {@code market-service}) are discarded
 * without DLT routing. Messages on the shared {@code accounting.events} topic
 * are routed by {@code eventType}.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class AccountingHoldKafkaListenerTest {

    private static final String ENVELOPE = "{\"event_id\":\"6f1c2b9e-3d4a-4b8e-9f00-1a2b3c4d5e6f\","
            + "\"event_type\":\"%s\",\"event_version\":1,\"timestamp\":\"2026-10-04T12:00:00Z\","
            + "\"producer\":\"tema-08-accounting-service\",\"payload\":%s}";

    private static final String SELF_ENVELOPE = "{\"event_id\":\"6f1c2b9e-3d4a-4b8e-9f00-1a2b3c4d5e6f\","
            + "\"event_type\":\"%s\",\"event_version\":1,\"timestamp\":\"2026-10-04T12:00:00Z\","
            + "\"producer\":\"market-service\",\"payload\":%s}";

    @Mock
    private AccountingHoldEventHandler accountingHoldEventHandler;

    @Mock
    private AccountingLifePurchaseEventHandler accountingLifePurchaseEventHandler;

    @Mock
    private AccountingItemCreditedEventHandler accountingItemCreditedEventHandler;

    @Mock
    private AccountingItemCreditFailedEventHandler accountingItemCreditFailedEventHandler;

    @Mock
    private AccountingItemRevocationEventHandler accountingItemRevocationEventHandler;

    @Mock
    private AccountingCollectivePurchaseEventHandler accountingCollectivePurchaseEventHandler;

    private AccountingHoldKafkaListener listener;

    @BeforeEach
    void setUp() {
        SagaEventParser parser = new SagaEventParser(new MappersConfig().objectMapper());
        listener = new AccountingHoldKafkaListener(parser, accountingHoldEventHandler,
                accountingLifePurchaseEventHandler, accountingItemCreditedEventHandler,
                accountingItemCreditFailedEventHandler, accountingItemRevocationEventHandler,
                accountingCollectivePurchaseEventHandler);
    }

    @ParameterizedTest
    @ValueSource(strings = {"COLLECTIVE_PURCHASE_CONFIRMED", "COLLECTIVE_PURCHASE_REJECTED"})
    @DisplayName("onMessage: a collective charge answer is parsed with its own payload and delegated to the "
            + "collective purchase handler (US-9474 T02)")
    void onMessage_shouldRouteCollectivePurchaseAnswers(String eventType) {
        UUID organizationId = UUID.fromString("0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a");
        listener.onMessage(envelope(eventType,
                "{\"order_id\":\"5d7c0b55-3f4e-4c1a-9e2d-7a8b9c0d1e2f\",\"course_id\":\"COURSE_PROG4_2026\","
                        + "\"reason\":\"HOLD_SET_MISMATCH\",\"hold_ids\":[\"hld-1\"],\"total_amount\":100.00}"),
                organizationId.toString().getBytes(StandardCharsets.UTF_8));

        ArgumentCaptor<EventEnvelope<CollectivePurchaseEventDto>> captor =
                ArgumentCaptor.forClass(EventEnvelope.class);
        verify(accountingCollectivePurchaseEventHandler).handle(captor.capture());
        CollectivePurchaseEventDto payload = captor.getValue().payload();
        assertThat(captor.getValue().eventType()).isEqualTo(eventType);
        assertThat(captor.getValue().organizationId()).isEqualTo(organizationId);
        assertThat(payload.orderId()).isEqualTo("5d7c0b55-3f4e-4c1a-9e2d-7a8b9c0d1e2f");
        assertThat(payload.courseId()).isEqualTo("COURSE_PROG4_2026");
        assertThat(payload.reason()).isEqualTo("HOLD_SET_MISMATCH");
        assertThat(payload.holdIds()).containsExactly("hld-1");
        verify(accountingHoldEventHandler, never()).handle(any());
    }

    @Test
    @DisplayName("onMessage: BALANCE_DEBITED of a collective charge is acked and ignored (US-9474 T02)")
    void onMessage_shouldIgnoreBalanceDebited() {
        listener.onMessage(envelope("BALANCE_DEBITED",
                "{\"student_id\":\"usr-1\",\"course_id\":\"COURSE_PROG4_2026\",\"amount\":400}"));

        verifyNoInteractions(accountingHoldEventHandler, accountingLifePurchaseEventHandler,
                accountingItemCreditedEventHandler, accountingItemCreditFailedEventHandler,
                accountingItemRevocationEventHandler, accountingCollectivePurchaseEventHandler);
    }

    @Test
    @DisplayName("onMessage: without a collective purchase handler, its answer is acked and ignored")
    void onMessage_shouldAckCollectiveAnswer_whenNoHandlerIsWired() {
        AccountingHoldKafkaListener minimal = new AccountingHoldKafkaListener(
                new SagaEventParser(new MappersConfig().objectMapper()), accountingHoldEventHandler,
                accountingLifePurchaseEventHandler);

        minimal.onMessage(envelope("COLLECTIVE_PURCHASE_CONFIRMED",
                "{\"order_id\":\"5d7c0b55-3f4e-4c1a-9e2d-7a8b9c0d1e2f\",\"course_id\":\"C\"}"));

        verify(accountingHoldEventHandler, never()).handle(any());
    }

    private static String envelope(String eventType, String payload) {
        return String.format(ENVELOPE, eventType, payload);
    }

    @Test
    @DisplayName("onMessage: a malformed payload propagates MalformedEventException, never reaching a handler")
    void onMessage_shouldPropagateMalformedEventException_andNeverCallHandler() {
        assertThatThrownBy(() -> listener.onMessage("not valid json"))
                .isInstanceOf(MalformedEventException.class);

        verify(accountingHoldEventHandler, never()).handle(any());
        verifyNoInteractions(accountingLifePurchaseEventHandler);
    }

    @Test
    @DisplayName("onMessage: an envelope without producer is malformed")
    void onMessage_shouldRejectEnvelopeWithoutProducer() {
        assertThatThrownBy(() -> listener.onMessage("{\"event_type\":\"HOLD_CREATED\",\"payload\":{}}"))
                .isInstanceOf(MalformedEventException.class);
    }

    @Test
    @DisplayName("onMessage: an envelope with producer but without eventType is malformed")
    void onMessage_shouldRejectEnvelopeWithProducerButWithoutEventType() {
        assertThatThrownBy(() -> listener.onMessage(
                "{\"producer\":\"tema-08-accounting-service\",\"payload\":{}}"))
                .isInstanceOf(MalformedEventException.class);
    }

    @Test
    @DisplayName("onMessage: a hold event is parsed as HoldEventDto and delegated to the hold handler")
    void onMessage_shouldParseAndDelegateHoldEvent() {
        listener.onMessage(envelope("HOLD_CREATED",
                "{\"correlation_id\":\"c-1\",\"hold_id\":\"hld-1\",\"expires_at\":\"2026-10-04T12:05:00Z\"}"));

        ArgumentCaptor<EventEnvelope<HoldEventDto>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(accountingHoldEventHandler).handle(captor.capture());
        assertThat(captor.getValue().payload().holdId()).isEqualTo("hld-1");
        verifyNoInteractions(accountingLifePurchaseEventHandler);
    }

    @Test
    @DisplayName("onMessage: HOLD_INCREASED from Accounting is parsed as HoldEventDto and delegated to the hold "
            + "handler (US-9472 T02)")
    void onMessage_shouldParseAndDelegateHoldIncreased() {
        listener.onMessage(envelope("HOLD_INCREASED",
                "{\"correlation_id\":\"c-1\",\"hold_id\":\"hld-1\",\"amount\":250.00}"));

        ArgumentCaptor<EventEnvelope<HoldEventDto>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(accountingHoldEventHandler).handle(captor.capture());
        assertThat(captor.getValue().eventType()).isEqualTo("HOLD_INCREASED");
        assertThat(captor.getValue().payload().amount()).isEqualByComparingTo("250.00");
    }

    @Test
    @DisplayName("onMessage: LIFE_PURCHASE_REJECTED is parsed with its own payload and delegated to the life handler")
    void onMessage_shouldRouteLifePurchaseRejected() {
        listener.onMessage(envelope("LIFE_PURCHASE_REJECTED",
                "{\"order_id\":\"c73e1c66-419b-4b21-b0db-6e65b7f1165d\",\"student_id\":\"usr-1\","
                        + "\"course_id\":\"COURSE_PROG4_2026\",\"quantity\":1,\"reason\":\"ACCOUNT_INACTIVE\","
                        + "\"message\":\"Cuenta inactiva\"}"));

        ArgumentCaptor<EventEnvelope<LifePurchaseRejectedPayloadDto>> captor =
                ArgumentCaptor.forClass(EventEnvelope.class);
        verify(accountingLifePurchaseEventHandler).handle(captor.capture());
        LifePurchaseRejectedPayloadDto payload = captor.getValue().payload();
        assertThat(payload.orderId()).isEqualTo("c73e1c66-419b-4b21-b0db-6e65b7f1165d");
        assertThat(payload.reason()).isEqualTo("ACCOUNT_INACTIVE");
        assertThat(payload.quantity()).isEqualTo(1);
        verify(accountingHoldEventHandler, never()).handle(any());
        verifyNoInteractions(accountingItemCreditedEventHandler);
    }

    @Test
    @DisplayName("onMessage: ITEM_CREDITED is parsed with its own payload and delegated to the item handler")
    void onMessage_shouldRouteItemCredited() {
        listener.onMessage(envelope("ITEM_CREDITED",
                "{\"student_id\":\"usr-1\",\"course_id\":\"COURSE_PROG4_2026\","
                        + "\"item_instance_id\":\"item-inst-1\",\"item_name\":\"Escudo\",\"item_type\":\"SHIELD\","
                        + "\"source_reference_id\":\"c73e1c66-419b-4b21-b0db-6e65b7f1165d\"}"));

        ArgumentCaptor<EventEnvelope<ItemCreditedPayloadDto>> captor =
                ArgumentCaptor.forClass(EventEnvelope.class);
        verify(accountingItemCreditedEventHandler).handle(captor.capture());
        ItemCreditedPayloadDto payload = captor.getValue().payload();
        assertThat(payload.sourceReferenceId()).isEqualTo("c73e1c66-419b-4b21-b0db-6e65b7f1165d");
        assertThat(payload.itemType()).isEqualTo(ItemType.SHIELD);
        assertThat(payload.itemInstanceId()).isEqualTo("item-inst-1");
        verify(accountingHoldEventHandler, never()).handle(any());
        verifyNoInteractions(accountingLifePurchaseEventHandler);
        verifyNoInteractions(accountingItemCreditFailedEventHandler);
    }

    @Test
    @DisplayName("onMessage: ITEM_CREDIT_FAILED is parsed with its own payload and delegated to credit failed handler")
    void onMessage_shouldRouteItemCreditFailed() {
        listener.onMessage(envelope("ITEM_CREDIT_FAILED",
                "{\"student_id\":\"usr-1\",\"course_id\":\"COURSE_PROG4_2026\","
                        + "\"source_reference_id\":\"c73e1c66-419b-4b21-b0db-6e65b7f1165d\","
                        + "\"reason\":\"ITEM_PROVISION_SERVICE_UNAVAILABLE\","
                        + "\"message\":\"Fallo al acreditar\"}"));

        ArgumentCaptor<EventEnvelope<ItemCreditFailedPayloadDto>> captor =
                ArgumentCaptor.forClass(EventEnvelope.class);
        verify(accountingItemCreditFailedEventHandler).handle(captor.capture());
        ItemCreditFailedPayloadDto payload = captor.getValue().payload();
        assertThat(payload.sourceReferenceId()).isEqualTo("c73e1c66-419b-4b21-b0db-6e65b7f1165d");
        assertThat(payload.studentId()).isEqualTo("usr-1");
        assertThat(payload.courseId()).isEqualTo("COURSE_PROG4_2026");
        assertThat(payload.reason()).isEqualTo("ITEM_PROVISION_SERVICE_UNAVAILABLE");
        assertThat(payload.message()).isEqualTo("Fallo al acreditar");
        verify(accountingHoldEventHandler, never()).handle(any());
        verifyNoInteractions(accountingLifePurchaseEventHandler);
        verifyNoInteractions(accountingItemCreditedEventHandler);
        verifyNoInteractions(accountingItemRevocationEventHandler);
    }

    @Test
    @DisplayName("onMessage: ITEM_REVOKED is parsed with its own payload and delegated to revocation handler")
    void onMessage_shouldRouteItemRevoked() {
        listener.onMessage(envelope("ITEM_REVOKED",
                "{\"correlation_id\":\"c-123\",\"order_id\":\"c73e1c66-419b-4b21-b0db-6e65b7f1165d\","
                        + "\"student_id\":\"usr-1\",\"course_id\":\"COURSE_PROG4_2026\",\"revoked_item_count\":1}"));

        ArgumentCaptor<EventEnvelope<ItemRevokedPayloadDto>> captor =
                ArgumentCaptor.forClass(EventEnvelope.class);
        verify(accountingItemRevocationEventHandler).handleItemRevoked(captor.capture());
        ItemRevokedPayloadDto payload = captor.getValue().payload();
        assertThat(payload.correlationId()).isEqualTo("c-123");
        assertThat(payload.orderId()).isEqualTo("c73e1c66-419b-4b21-b0db-6e65b7f1165d");
        assertThat(payload.studentId()).isEqualTo("usr-1");
        assertThat(payload.courseId()).isEqualTo("COURSE_PROG4_2026");
        assertThat(payload.revokedItemCount()).isEqualTo(1);
        verify(accountingHoldEventHandler, never()).handle(any());
        verifyNoInteractions(accountingLifePurchaseEventHandler);
        verifyNoInteractions(accountingItemCreditedEventHandler);
        verifyNoInteractions(accountingItemCreditFailedEventHandler);
    }

    @Test
    @DisplayName("onMessage: ITEM_REVOKE_FAILED is parsed with its own payload and delegated to revocation handler")
    void onMessage_shouldRouteItemRevokeFailed() {
        listener.onMessage(envelope("ITEM_REVOKE_FAILED",
                "{\"correlation_id\":\"c-123\",\"order_id\":\"c73e1c66-419b-4b21-b0db-6e65b7f1165d\","
                        + "\"student_id\":\"usr-1\",\"course_id\":\"COURSE_PROG4_2026\","
                        + "\"reason\":\"USER_NOT_FOUND\",\"message\":\"Usuario no encontrado\"}"));

        ArgumentCaptor<EventEnvelope<ItemRevokeFailedPayloadDto>> captor =
                ArgumentCaptor.forClass(EventEnvelope.class);
        verify(accountingItemRevocationEventHandler).handleItemRevokeFailed(captor.capture());
        ItemRevokeFailedPayloadDto payload = captor.getValue().payload();
        assertThat(payload.correlationId()).isEqualTo("c-123");
        assertThat(payload.orderId()).isEqualTo("c73e1c66-419b-4b21-b0db-6e65b7f1165d");
        assertThat(payload.studentId()).isEqualTo("usr-1");
        assertThat(payload.courseId()).isEqualTo("COURSE_PROG4_2026");
        assertThat(payload.reason()).isEqualTo("USER_NOT_FOUND");
        assertThat(payload.message()).isEqualTo("Usuario no encontrado");
        verify(accountingHoldEventHandler, never()).handle(any());
        verifyNoInteractions(accountingLifePurchaseEventHandler);
        verifyNoInteractions(accountingItemCreditedEventHandler);
        verifyNoInteractions(accountingItemCreditFailedEventHandler);
    }

    @Test
    @DisplayName("onMessage: another Accounting event (or Mercado's own command) on the shared topic is ignored, not DLT'd")
    void onMessage_shouldIgnoreOtherEventTypes() {
        listener.onMessage(envelope("SOME_UNKNOWN_EVENT", "{\"student_id\":\"usr-1\",\"amount\":1}"));
        listener.onMessage(envelope("HOLD_CREATE_REQUESTED", "{\"order_id\":\"x\",\"amount\":10}"));

        verify(accountingHoldEventHandler, never()).handle(any());
        verifyNoInteractions(accountingLifePurchaseEventHandler);
        verifyNoInteractions(accountingItemCreditedEventHandler);
        verifyNoInteractions(accountingItemCreditFailedEventHandler);
        verifyNoInteractions(accountingItemRevocationEventHandler);
    }

    @Test
    @DisplayName("onMessage: LIFE_CREDITED is parsed with LifeCreditedPayloadDto and delegated to the life handler")
    void onMessage_shouldRouteLifeCredited() {
        listener.onMessage(envelope("LIFE_CREDITED",
                "{\"student_id\":\"usr-1\",\"course_id\":\"COURSE_PROG4_2026\",\"lives_awarded\":1,"
                        + "\"current_lives\":3,\"movement_type\":\"LIFE_PURCHASE_CREDIT\","
                        + "\"source_reference_id\":\"42\"}"));

        ArgumentCaptor<EventEnvelope<LifeCreditedPayloadDto>> captor =
                ArgumentCaptor.forClass(EventEnvelope.class);
        verify(accountingLifePurchaseEventHandler).handleLifeCredited(captor.capture());
        LifeCreditedPayloadDto payload = captor.getValue().payload();
        assertThat(payload.sourceReferenceId()).isEqualTo("42");
        assertThat(payload.livesAwarded()).isEqualTo(1);
        assertThat(payload.currentLives()).isEqualTo(3);
        assertThat(payload.movementType()).isEqualTo(LifeMovementType.LIFE_PURCHASE_CREDIT);
        verify(accountingHoldEventHandler, never()).handle(any());
        verifyNoInteractions(accountingItemCreditedEventHandler);
        verifyNoInteractions(accountingItemCreditFailedEventHandler);
        verifyNoInteractions(accountingItemRevocationEventHandler);
    }

    @Test
    @DisplayName("onMessage: LIFE_PURCHASE_REJECTED exactly as Accounting emits it (numeric orderId, correlationId) is routed")
    void onMessage_shouldRouteAccountingShapedLifePurchaseRejected() {
        listener.onMessage(envelope("LIFE_PURCHASE_REJECTED",
                "{\"correlation_id\":\"0b8e9d52-6f0e-4c2a-9c55-2a3b1d0e9f11\",\"order_id\":\"42\","
                        + "\"student_id\":\"usr-1\",\"course_id\":\"COURSE_PROG4_2026\",\"quantity\":2,"
                        + "\"reason\":\"ACCOUNT_NOT_FOUND\",\"message\":\"Cuenta inexistente\"}"));

        ArgumentCaptor<EventEnvelope<LifePurchaseRejectedPayloadDto>> captor =
                ArgumentCaptor.forClass(EventEnvelope.class);
        verify(accountingLifePurchaseEventHandler).handle(captor.capture());
        assertThat(captor.getValue().payload().orderId()).isEqualTo("42");
        assertThat(captor.getValue().payload().reason()).isEqualTo("ACCOUNT_NOT_FOUND");
    }

    @Test
    @DisplayName("onMessage: HOLDS_EXPIRY_EXTENDED is routed to accountingHoldEventHandler.handleHoldsExpiryExtended")
    void onMessage_shouldRouteHoldsExpiryExtended() {
        listener.onMessage(envelope("HOLDS_EXPIRY_EXTENDED",
                "{\"correlation_id\":\"6f1c2b9e-3d4a-4b8e-9f00-1a2b3c4d5e6f\",\"order_id\":\"ord-uuid-1\","
                        + "\"extended_hold_ids\":[\"hld-1\",\"hld-2\"]}"));

        ArgumentCaptor<EventEnvelope<HoldsExpiryExtendedDto>> captor =
                ArgumentCaptor.forClass(EventEnvelope.class);
        verify(accountingHoldEventHandler).handleHoldsExpiryExtended(captor.capture());
        HoldsExpiryExtendedDto payload = captor.getValue().payload();
        assertThat(payload.correlationId()).isEqualTo("6f1c2b9e-3d4a-4b8e-9f00-1a2b3c4d5e6f");
        assertThat(payload.orderId()).isEqualTo("ord-uuid-1");
        assertThat(payload.extendedHoldIds()).containsExactly("hld-1", "hld-2");
        verify(accountingHoldEventHandler, never()).handle(any());
        verifyNoInteractions(accountingLifePurchaseEventHandler);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "HOLD_CREATE_REQUESTED",
            "HOLD_INCREASE_REQUESTED",
            "HOLD_CONFIRM_REQUESTED",
            "HOLD_RELEASE_REQUESTED",
            "HOLD_EXPIRY_EXTEND_REQUESTED"
    })
    @DisplayName("onMessage: self-published commands with producer market-service are discarded without routing to DLT")
    void onMessage_shouldDiscardSelfPublishedCommands(String commandType) {
        String selfMessage = String.format(SELF_ENVELOPE, commandType,
                "{\"order_id\":\"6f1c2b9e-3d4a-4b8e-9f00-1a2b3c4d5e6f\"}");

        listener.onMessage(selfMessage);

        verify(accountingHoldEventHandler, never()).handle(any());
        verify(accountingHoldEventHandler, never()).handleHoldsExpiryExtended(any());
        verifyNoInteractions(accountingLifePurchaseEventHandler);
    }

    @Test
    @DisplayName("onMessage: @KafkaListener sets concurrency from property market.messaging.accounting-holds-concurrency")
    void onMessage_declaresConcurrencyFromProperty() throws NoSuchMethodException {
        KafkaListener annotation =
                AccountingHoldKafkaListener.class.getMethod("onMessage", String.class, byte[].class)
                        .getAnnotation(KafkaListener.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.concurrency()).isEqualTo("${market.messaging.accounting-holds-concurrency:"
                + MessagingProperties.DEFAULT_ACCOUNTING_HOLDS_CONCURRENCY + "}");
    }
}
