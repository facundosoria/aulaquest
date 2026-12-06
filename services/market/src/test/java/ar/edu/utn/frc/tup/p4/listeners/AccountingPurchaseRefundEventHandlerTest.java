package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.exceptions.MissingOrganizationEventException;
import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditRefundService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("AccountingPurchaseRefundEventHandler: PURCHASE_REFUNDED / PURCHASE_REFUND_REJECTED")
class AccountingPurchaseRefundEventHandlerTest {

    private static final UUID ORG = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER_ORG = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final String CORRELATION = "6d70d204-d33d-47ea-9751-f12ab7f718a2";
    private static final String ORDER_ID = "c73e1c66-419b-4b21-b0db-6e65b7f1165d";
    private static final String HOLD_ID = "5b0b5f8e-35a3-4a43-bf63-3a3c1f0e4b11";

    @Mock
    private ProcessedEventService processedEventService;

    @Mock
    private AiCreditRefundService refundService;

    @Mock
    private AiCreditOrderRepository repository;

    @Mock
    private PlatformTransactionManager transactionManager;

    private AccountingPurchaseRefundEventHandler handler;
    private AiCreditOrderEntity order;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        handler = new AccountingPurchaseRefundEventHandler(processedEventService, refundService, repository,
                new TransactionTemplate(transactionManager));
        order = AiCreditOrderEntity.builder().id(9L).organizationId(ORG).build();
    }

    private static EventEnvelope<PurchaseRefundedPayloadDto> refunded(UUID organization) {
        return EventEnvelope.of(AccountingPurchaseRefundEventHandler.EVENT_TYPE_PURCHASE_REFUNDED,
                "accounting-service", new PurchaseRefundedPayloadDto(CORRELATION, ORDER_ID, HOLD_ID, "s", "c",
                        new BigDecimal("250.00"), "rev", "orig")).withOrganization(organization);
    }

    private static EventEnvelope<PurchaseRefundRejectedPayloadDto> rejected(UUID organization) {
        return EventEnvelope.of(AccountingPurchaseRefundEventHandler.EVENT_TYPE_PURCHASE_REFUND_REJECTED,
                "accounting-service", new PurchaseRefundRejectedPayloadDto(CORRELATION, ORDER_ID, HOLD_ID,
                        "ACCOUNT_INACTIVE")).withOrganization(organization);
    }

    @Test
    @DisplayName("consumes exactly the two refund answers")
    void consumes() {
        assertThat(AccountingPurchaseRefundEventHandler.consumes("PURCHASE_REFUNDED")).isTrue();
        assertThat(AccountingPurchaseRefundEventHandler.consumes("PURCHASE_REFUND_REJECTED")).isTrue();
        assertThat(AccountingPurchaseRefundEventHandler.consumes("PURCHASE_REFUND_REQUESTED")).isFalse();
        assertThat(AccountingPurchaseRefundEventHandler.consumes("HOLD_CONFIRMED")).isFalse();
        assertThat(AccountingPurchaseRefundEventHandler.consumes(null)).isFalse();
    }

    @Test
    @DisplayName("PURCHASE_REFUNDED: resolved, deduped once and applied to the reloaded order")
    void refunded_isAppliedOnce() {
        EventEnvelope<PurchaseRefundedPayloadDto> envelope = refunded(ORG);
        AiCreditOrderEntity managed = AiCreditOrderEntity.builder().id(9L).organizationId(ORG).build();
        when(refundService.resolveAnswer(CORRELATION, ORDER_ID, HOLD_ID)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(ORG, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS,
                envelope.eventId(), "PURCHASE_REFUNDED")).thenReturn(true);
        when(repository.findById(9L)).thenReturn(Optional.of(managed));

        handler.handleRefunded(envelope);

        verify(refundService).applyRefunded(managed, envelope.payload());
    }

    @Test
    @DisplayName("PURCHASE_REFUND_REJECTED: resolved, deduped once and applied")
    void rejected_isAppliedOnce() {
        EventEnvelope<PurchaseRefundRejectedPayloadDto> envelope = rejected(ORG);
        when(refundService.resolveAnswer(CORRELATION, ORDER_ID, HOLD_ID)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(ORG, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS,
                envelope.eventId(), "PURCHASE_REFUND_REJECTED")).thenReturn(true);
        when(repository.findById(9L)).thenReturn(Optional.of(order));

        handler.handleRejected(envelope);

        verify(refundService).applyRejected(order, envelope.payload());
    }

    @Test
    @DisplayName("a duplicate answer is a no-op")
    void duplicate_isNoOp() {
        EventEnvelope<PurchaseRefundedPayloadDto> envelope = refunded(ORG);
        when(refundService.resolveAnswer(CORRELATION, ORDER_ID, HOLD_ID)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(false);

        handler.handleRefunded(envelope);

        verify(refundService, never()).applyRefunded(any(), any());
        verify(repository, never()).findById(any());
    }

    @Test
    @DisplayName("a duplicate rejection is a no-op")
    void duplicateRejection_isNoOp() {
        when(refundService.resolveAnswer(CORRELATION, ORDER_ID, HOLD_ID)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(false);

        handler.handleRejected(rejected(ORG));

        verify(refundService, never()).applyRejected(any(), any());
    }

    @Test
    @DisplayName("an answer about an unknown order is acked without a dedupe row")
    void unknownOrder_isAcked() {
        when(refundService.resolveAnswer(CORRELATION, ORDER_ID, HOLD_ID)).thenReturn(Optional.empty());

        handler.handleRefunded(refunded(ORG));

        verifyNoInteractions(processedEventService);
        verify(refundService, never()).applyRefunded(any(), any());
    }

    @Test
    @DisplayName("an answer about an unknown order without organization is malformed")
    void unknownOrderWithoutOrganization_isMalformed() {
        when(refundService.resolveAnswer(CORRELATION, ORDER_ID, HOLD_ID)).thenReturn(Optional.empty());

        EventEnvelope<PurchaseRefundRejectedPayloadDto> withoutOrganization = EventEnvelope.of(
                AccountingPurchaseRefundEventHandler.EVENT_TYPE_PURCHASE_REFUND_REJECTED, "accounting-service",
                new PurchaseRefundRejectedPayloadDto(CORRELATION, ORDER_ID, HOLD_ID, "ACCOUNT_INACTIVE"));

        assertThatThrownBy(() -> handler.handleRejected(withoutOrganization))
                .isInstanceOf(MissingOrganizationEventException.class);
    }

    @Test
    @DisplayName("an answer from another organization than the order's is rejected before any write")
    void organizationMismatch_isRejected() {
        when(refundService.resolveAnswer(CORRELATION, ORDER_ID, HOLD_ID)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> handler.handleRefunded(refunded(OTHER_ORG)))
                .isInstanceOf(MalformedEventException.class);
        verifyNoInteractions(processedEventService);
    }

    @Test
    @DisplayName("an order that vanished after resolution is skipped")
    void vanishedOrder_isSkipped() {
        when(refundService.resolveAnswer(CORRELATION, ORDER_ID, HOLD_ID)).thenReturn(Optional.of(order));
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(true);
        when(repository.findById(9L)).thenReturn(Optional.empty());

        handler.handleRefunded(refunded(ORG));

        verify(refundService, never()).applyRefunded(any(), any());
    }

    @Test
    @DisplayName("an envelope of another type, or without payload, is ignored")
    void invalidEnvelopes_areIgnored() {
        handler.handleRefunded(null);
        handler.handleRejected(null);
        handler.handleRefunded(EventEnvelope.of("HOLD_CONFIRMED", "accounting-service",
                new PurchaseRefundedPayloadDto(CORRELATION, ORDER_ID, HOLD_ID, null, null, null, null, null)));
        handler.handleRejected(EventEnvelope.of("PURCHASE_REFUNDED", "accounting-service",
                new PurchaseRefundRejectedPayloadDto(CORRELATION, ORDER_ID, HOLD_ID, "X")));
        handler.handleRefunded(EventEnvelope.<PurchaseRefundedPayloadDto>of(
                AccountingPurchaseRefundEventHandler.EVENT_TYPE_PURCHASE_REFUNDED, "accounting-service", null));

        verifyNoInteractions(refundService, processedEventService);
    }

    @ParameterizedTest(name = "correlation \"{0}\" passed through")
    @NullAndEmptySource
    @ValueSource(strings = {"not-a-uuid"})
    @DisplayName("the handler passes any correlation to the resolver, which falls back to the hold")
    void anyCorrelation_isResolvedByTheService(String correlation) {
        EventEnvelope<PurchaseRefundRejectedPayloadDto> envelope = EventEnvelope.of(
                AccountingPurchaseRefundEventHandler.EVENT_TYPE_PURCHASE_REFUND_REJECTED, "accounting-service",
                new PurchaseRefundRejectedPayloadDto(correlation, ORDER_ID, HOLD_ID, "HOLD_NOT_FOUND"))
                .withOrganization(ORG);
        when(refundService.resolveAnswer(correlation, ORDER_ID, HOLD_ID)).thenReturn(Optional.empty());

        handler.handleRejected(envelope);

        verify(refundService).resolveAnswer(correlation, ORDER_ID, HOLD_ID);
    }
}
