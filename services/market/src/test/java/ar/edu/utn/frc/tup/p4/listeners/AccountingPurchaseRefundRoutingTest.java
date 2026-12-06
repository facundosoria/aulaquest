package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** {@code AccountingHoldKafkaListener} routes the refund answers (tpi-market#375). */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
@DisplayName("AccountingHoldKafkaListener: refund answers routing")
class AccountingPurchaseRefundRoutingTest {

    private static final String ENVELOPE = "{\"event_id\":\"6f1c2b9e-3d4a-4b8e-9f00-1a2b3c4d5e6f\","
            + "\"event_type\":\"%s\",\"event_version\":1,\"timestamp\":\"2026-11-07T12:00:00Z\","
            + "\"producer\":\"%s\",\"payload\":%s}";

    private static final UUID ORG = UUID.fromString("0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a");

    @Mock private AccountingHoldEventHandler holdHandler;
    @Mock private AccountingLifePurchaseEventHandler lifeHandler;
    @Mock private AccountingItemCreditedEventHandler itemCreditedHandler;
    @Mock private AccountingItemCreditFailedEventHandler itemCreditFailedHandler;
    @Mock private AccountingItemRevocationEventHandler revocationHandler;
    @Mock private AccountingCollectivePurchaseEventHandler collectiveHandler;
    @Mock private AccountingPurchaseRefundEventHandler refundHandler;

    private SagaEventParser parser;
    private AccountingHoldKafkaListener listener;

    @BeforeEach
    void setUp() {
        parser = new SagaEventParser(new MappersConfig().objectMapper());
        listener = new AccountingHoldKafkaListener(parser, holdHandler, lifeHandler, itemCreditedHandler,
                itemCreditFailedHandler, revocationHandler, collectiveHandler);
        listener.setPurchaseRefundHandler(refundHandler);
    }

    private static String envelope(String eventType, String producer, String payload) {
        return String.format(ENVELOPE, eventType, producer, payload);
    }

    private static byte[] org() {
        return ORG.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("PURCHASE_REFUNDED is parsed with its payload and delegated")
    void refunded_isRouted() {
        listener.onMessage(envelope("PURCHASE_REFUNDED", "tema-08-accounting-service",
                "{\"correlation_id\":\"6d70d204-d33d-47ea-9751-f12ab7f718a2\","
                        + "\"order_id\":\"c73e1c66-419b-4b21-b0db-6e65b7f1165d\","
                        + "\"hold_id\":\"5b0b5f8e-35a3-4a43-bf63-3a3c1f0e4b11\",\"student_id\":\"s-1\","
                        + "\"course_id\":\"C\",\"amount\":250.00,"
                        + "\"reversal_entry_id\":\"11111111-2222-4333-8444-555555555555\","
                        + "\"original_entry_id\":\"66666666-7777-4888-9999-000000000000\",\"extra\":1}"), org());

        ArgumentCaptor<EventEnvelope<PurchaseRefundedPayloadDto>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(refundHandler).handleRefunded(captor.capture());
        PurchaseRefundedPayloadDto payload = captor.getValue().payload();
        assertThat(captor.getValue().organizationId()).isEqualTo(ORG);
        assertThat(payload.correlationId()).isEqualTo("6d70d204-d33d-47ea-9751-f12ab7f718a2");
        assertThat(payload.orderId()).isEqualTo("c73e1c66-419b-4b21-b0db-6e65b7f1165d");
        assertThat(payload.holdId()).isEqualTo("5b0b5f8e-35a3-4a43-bf63-3a3c1f0e4b11");
        assertThat(payload.amount()).isEqualByComparingTo("250.00");
        assertThat(payload.reversalEntryId()).isEqualTo("11111111-2222-4333-8444-555555555555");
        assertThat(payload.originalEntryId()).isEqualTo("66666666-7777-4888-9999-000000000000");
        verify(refundHandler, never()).handleRejected(any());
        verifyNoInteractions(holdHandler);
    }

    @Test
    @DisplayName("PURCHASE_REFUND_REJECTED is parsed with its payload and delegated")
    void rejected_isRouted() {
        listener.onMessage(envelope("PURCHASE_REFUND_REJECTED", "tema-08-accounting-service",
                "{\"correlation_id\":\"6d70d204-d33d-47ea-9751-f12ab7f718a2\","
                        + "\"order_id\":\"c73e1c66-419b-4b21-b0db-6e65b7f1165d\","
                        + "\"hold_id\":\"5b0b5f8e-35a3-4a43-bf63-3a3c1f0e4b11\",\"reason\":\"AMOUNT_MISMATCH\"}"),
                org());

        ArgumentCaptor<EventEnvelope<PurchaseRefundRejectedPayloadDto>> captor =
                ArgumentCaptor.forClass(EventEnvelope.class);
        verify(refundHandler).handleRejected(captor.capture());
        assertThat(captor.getValue().payload().reason()).isEqualTo("AMOUNT_MISMATCH");
        verify(refundHandler, never()).handleRefunded(any());
        verifyNoInteractions(holdHandler);
    }

    @Test
    @DisplayName("Mercado's own PURCHASE_REFUND_REQUESTED on the shared topic is discarded")
    void ownCommand_isDiscarded() {
        listener.onMessage(envelope("PURCHASE_REFUND_REQUESTED", "market-service",
                "{\"order_id\":\"c73e1c66-419b-4b21-b0db-6e65b7f1165d\"}"), org());

        verifyNoInteractions(refundHandler, holdHandler, lifeHandler, collectiveHandler);
    }

    @Test
    @DisplayName("without a refund handler, an answer is acked and ignored")
    void withoutHandler_isAcked() {
        AccountingHoldKafkaListener withoutRefunds = new AccountingHoldKafkaListener(parser, holdHandler, lifeHandler,
                itemCreditedHandler, itemCreditFailedHandler, revocationHandler, collectiveHandler);

        withoutRefunds.onMessage(envelope("PURCHASE_REFUNDED", "tema-08-accounting-service",
                "{\"order_id\":\"c73e1c66-419b-4b21-b0db-6e65b7f1165d\"}"), org());
        withoutRefunds.onMessage(envelope("PURCHASE_REFUND_REJECTED", "tema-08-accounting-service",
                "{\"order_id\":\"c73e1c66-419b-4b21-b0db-6e65b7f1165d\"}"), org());

        verifyNoInteractions(holdHandler, lifeHandler, collectiveHandler, refundHandler);
    }

    @Test
    @DisplayName("other events never reach the refund handler")
    void otherEvents_doNotReachRefundHandler() {
        listener.onMessage(envelope("BALANCE_DEBITED", "tema-08-accounting-service",
                "{\"student_id\":\"usr-1\",\"course_id\":\"C\",\"amount\":400}"), org());

        verifyNoInteractions(refundHandler);
    }
}
