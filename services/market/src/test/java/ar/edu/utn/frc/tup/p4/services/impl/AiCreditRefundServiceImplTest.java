package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.PurchaseRefundClient;
import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.models.AiCreditClosureEvidence;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditSourceType;
import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("AiCreditRefundServiceImpl: PURCHASE_REFUND_REQUESTED lifecycle")
class AiCreditRefundServiceImplTest {

    private static final UUID ORG_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID LLM_ORDER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final String STUDENT = "11111111-1111-1111-1111-111111111111";
    private static final String COURSE = "course-ai-101";
    private static final String HOLD_ORDER_ID = "c73e1c66-419b-4b21-b0db-6e65b7f1165d";
    private static final String HOLD_ID = "5b0b5f8e-35a3-4a43-bf63-3a3c1f0e4b11";
    private static final AiCreditClosureEvidence EVIDENCE =
            new AiCreditClosureEvidence("CLOSED_UNDELIVERED", LocalDateTime.parse("2026-11-06T12:00:00"));

    @Mock
    private AiCreditOrderRepository repository;

    @Mock
    private PurchaseRefundClient refundClient;

    @Mock
    private PlatformTransactionManager transactionManager;

    private AiCreditsProperties properties;
    private AiCreditRefundServiceImpl service;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        properties = new AiCreditsProperties();
        properties.getRefund().setEnabled(true);
        properties.getRefund().setReplyTimeout(Duration.ofHours(1));
        service = new AiCreditRefundServiceImpl(repository, refundClient, properties,
                new TransactionTemplate(transactionManager));
        lenient().when(repository.save(any(AiCreditOrderEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static AiCreditOrderEntity charged() {
        return AiCreditOrderEntity.builder()
                .id(9L)
                .organizationId(ORG_ID)
                .courseId(COURSE)
                .studentId(STUDENT)
                .llmOrderId(LLM_ORDER_ID)
                .sourceType(AiCreditSourceType.ORDER)
                .sourceId("7")
                .offerRef("42")
                .creditsQuantity(50)
                .reservationStatus(AiCreditReservationStatus.RESERVED)
                .deliveryStatus(AiCreditDeliveryStatus.FAILED)
                .refundStatus(AiCreditRefundStatus.CLOSURE_REQUIRED)
                .holdId(HOLD_ID)
                .holdOrderId(HOLD_ORDER_ID)
                .chargedAmount(new BigDecimal("250.00"))
                .attempts(5)
                .build();
    }

    private PurchaseRefundRequestedPayloadDto sentCommand(UUID eventId) {
        ArgumentCaptor<PurchaseRefundRequestedPayloadDto> captor =
                ArgumentCaptor.forClass(PurchaseRefundRequestedPayloadDto.class);
        verify(refundClient).requestRefund(eq(ORG_ID), eq(9L), captor.capture(), eq(eventId));
        return captor.getValue();
    }

    @Nested
    @DisplayName("requestRefund")
    class RequestRefund {

        @Test
        @DisplayName("writes the command from the recorded charge and marks the order REQUESTED")
        void writesCommandAndMarksRequested() {
            AiCreditOrderEntity order = charged();
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));
            LocalDateTime before = LocalDateTime.now();

            AiCreditRefundOutcome outcome = service.requestRefund(LLM_ORDER_ID, EVIDENCE);

            assertThat(outcome).isEqualTo(AiCreditRefundOutcome.REQUESTED);
            assertThat(order.getRefundStatus()).isEqualTo(AiCreditRefundStatus.REQUESTED);
            assertThat(order.getRefundEventId()).isNotNull();
            assertThat(order.getRefundRequestedAt()).isAfterOrEqualTo(before);
            PurchaseRefundRequestedPayloadDto command = sentCommand(order.getRefundEventId());
            assertThat(command.orderId()).isEqualTo(HOLD_ORDER_ID);
            assertThat(command.holdId()).isEqualTo(HOLD_ID);
            assertThat(command.studentId()).isEqualTo(STUDENT);
            assertThat(command.courseId()).isEqualTo(COURSE);
            assertThat(command.amount()).isEqualByComparingTo("250.00");
            assertThat(command.reason()).isEqualTo(AiCreditRefundServiceImpl.REFUND_REASON);
            assertThat(command.llmOrderStatus()).isEqualTo("CLOSED_UNDELIVERED");
        }

        @Test
        @DisplayName("keeps LLM's closure evidence on the order")
        void keepsClosureEvidence() {
            AiCreditOrderEntity order = charged();
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));

            service.requestRefund(LLM_ORDER_ID, EVIDENCE);

            assertThat(order.getLlmOrderStatus()).isEqualTo("CLOSED_UNDELIVERED");
            assertThat(order.getLlmClosedAt()).isEqualTo(EVIDENCE.closedAt());
        }

        @Test
        @DisplayName("without an LLM state the command leaves llm_order_status out")
        void withoutLlmState() {
            AiCreditOrderEntity order = charged();
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));

            service.requestRefund(LLM_ORDER_ID, new AiCreditClosureEvidence(null, null));

            assertThat(sentCommand(order.getRefundEventId()).llmOrderStatus()).isNull();
        }

        @Test
        @DisplayName("an auction re-entry is refunded with the bid's hold order id, not the auction id")
        void auctionReEntry_usesTheBidHoldOrderId() {
            AiCreditOrderEntity order = charged();
            order.setSourceType(AiCreditSourceType.AUCTION);
            order.setSourceId(LLM_ORDER_ID.toString());
            String reEntryOrderId = "0d2f3c4b-5a69-4788-9a0b-1c2d3e4f5a6b";
            order.setHoldOrderId(reEntryOrderId);
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));

            service.requestRefund(LLM_ORDER_ID, EVIDENCE);

            assertThat(sentCommand(order.getRefundEventId()).orderId()).isEqualTo(reEntryOrderId)
                    .isNotEqualTo(LLM_ORDER_ID.toString());
        }

        @Test
        @DisplayName("a pending delivery is stopped so no credit follows the refund")
        void stopsPendingDelivery() {
            AiCreditOrderEntity order = charged();
            order.setDeliveryStatus(AiCreditDeliveryStatus.PENDING);
            order.setNextAttemptAt(LocalDateTime.now().plusMinutes(5));
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));

            service.requestRefund(LLM_ORDER_ID, EVIDENCE);

            assertThat(order.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.FAILED);
            assertThat(order.getNextAttemptAt()).isNull();
        }

        @Test
        @DisplayName("an order never marked for closure can still be refunded once LLM closed it")
        void withoutClosureMarker() {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(null);
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));

            assertThat(service.requestRefund(LLM_ORDER_ID, EVIDENCE)).isEqualTo(AiCreditRefundOutcome.REQUESTED);
        }

        @Test
        @DisplayName("a rejected refund can be requested again, with a new event id")
        void rejectedCanBeRequestedAgain() {
            AiCreditOrderEntity order = charged();
            UUID previous = UUID.randomUUID();
            order.setRefundStatus(AiCreditRefundStatus.REJECTED);
            order.setRefundEventId(previous);
            order.setRefundRejectionReason("ACCOUNT_INACTIVE");
            order.setRefundResolvedAt(LocalDateTime.now().minusDays(1));
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));

            assertThat(service.requestRefund(LLM_ORDER_ID, EVIDENCE)).isEqualTo(AiCreditRefundOutcome.REQUESTED);
            assertThat(order.getRefundEventId()).isNotEqualTo(previous);
            assertThat(order.getRefundRejectionReason()).isNull();
            assertThat(order.getRefundResolvedAt()).isNull();
        }

        @Test
        @DisplayName("flag off: nothing is read or written")
        void flagOff() {
            properties.getRefund().setEnabled(false);

            assertThat(service.requestRefund(LLM_ORDER_ID, EVIDENCE)).isEqualTo(AiCreditRefundOutcome.DISABLED);
            verifyNoInteractions(repository, refundClient);
        }

        @Test
        @DisplayName("unknown order: NOT_FOUND, nothing written")
        void unknownOrder() {
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.empty());

            assertThat(service.requestRefund(LLM_ORDER_ID, EVIDENCE)).isEqualTo(AiCreditRefundOutcome.NOT_FOUND);
            verifyNoInteractions(refundClient);
        }

        @Test
        @DisplayName("already requested: no second command")
        void alreadyRequested() {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(AiCreditRefundStatus.REQUESTED);
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));

            assertThat(service.requestRefund(LLM_ORDER_ID, EVIDENCE))
                    .isEqualTo(AiCreditRefundOutcome.ALREADY_REQUESTED);
            verifyNoInteractions(refundClient);
            verify(repository, never()).save(any());
        }

        @Test
        @DisplayName("already refunded: no second command")
        void alreadyRefunded() {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(AiCreditRefundStatus.REFUNDED);
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));

            assertThat(service.requestRefund(LLM_ORDER_ID, EVIDENCE))
                    .isEqualTo(AiCreditRefundOutcome.ALREADY_REFUNDED);
            verifyNoInteractions(refundClient);
        }

        @Test
        @DisplayName("delivered credits: nothing to give back")
        void deliveredDelivery() {
            AiCreditOrderEntity order = charged();
            order.setDeliveryStatus(AiCreditDeliveryStatus.DELIVERED);
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));

            assertThat(service.requestRefund(LLM_ORDER_ID, EVIDENCE)).isEqualTo(AiCreditRefundOutcome.DELIVERED);
            verifyNoInteractions(refundClient);
        }

        @Test
        @DisplayName("a reservation marked DELIVERED also counts as delivered")
        void deliveredReservation() {
            AiCreditOrderEntity order = charged();
            order.setReservationStatus(AiCreditReservationStatus.DELIVERED);
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));

            assertThat(service.requestRefund(LLM_ORDER_ID, EVIDENCE)).isEqualTo(AiCreditRefundOutcome.DELIVERED);
        }

        @ParameterizedTest(name = "missing {0}: MISSING_CHARGE")
        @ValueSource(strings = {"holdOrderId", "holdId", "chargedAmount"})
        @DisplayName("a missing part of the charge: no command, order kept for review with its evidence")
        void missingCharge(String missing) {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(null);
            order.setDeliveryStatus(AiCreditDeliveryStatus.PENDING);
            switch (missing) {
                case "holdOrderId" -> order.setHoldOrderId(null);
                case "holdId" -> order.setHoldId(null);
                default -> order.setChargedAmount(null);
            }
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));

            assertThat(service.requestRefund(LLM_ORDER_ID, EVIDENCE))
                    .isEqualTo(AiCreditRefundOutcome.MISSING_CHARGE);
            verifyNoInteractions(refundClient);
            assertThat(order.getRefundStatus()).isEqualTo(AiCreditRefundStatus.CLOSURE_REQUIRED);
            assertThat(order.getLlmOrderStatus()).isEqualTo("CLOSED_UNDELIVERED");
            assertThat(order.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.FAILED);
            verify(repository).save(order);
        }

        @ParameterizedTest(name = "hold id \"{0}\": MISSING_CHARGE")
        @ValueSource(strings = {"hold-test-999", "5B0B5F8E-35A3-4A43-BF63-3A3C1F0E4B11"})
        @DisplayName("a charge Accounting would reject (non-UUID hold) is not sent")
        void invalidHoldId(String holdId) {
            AiCreditOrderEntity order = charged();
            order.setHoldId(holdId);
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));

            assertThat(service.requestRefund(LLM_ORDER_ID, EVIDENCE))
                    .isEqualTo(AiCreditRefundOutcome.MISSING_CHARGE);
            verifyNoInteractions(refundClient);
        }

        @Test
        @DisplayName("a missing charge keeps an earlier REJECTED state")
        void missingCharge_keepsRejected() {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(AiCreditRefundStatus.REJECTED);
            order.setChargedAmount(null);
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));

            service.requestRefund(LLM_ORDER_ID, EVIDENCE);

            assertThat(order.getRefundStatus()).isEqualTo(AiCreditRefundStatus.REJECTED);
        }

        @Test
        @DisplayName("a failing outbox write propagates, so the transaction rolls back")
        void outboxFailurePropagates() {
            AiCreditOrderEntity order = charged();
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(order));
            doThrow(new IllegalStateException("outbox down")).when(refundClient)
                    .requestRefund(any(), anyLong(), any(), any());

            assertThatThrownBy(() -> service.requestRefund(LLM_ORDER_ID, EVIDENCE))
                    .isInstanceOf(IllegalStateException.class);
            verify(repository, never()).save(any());
        }

        @Test
        @DisplayName("arguments are required")
        void requiresArguments() {
            assertThatThrownBy(() -> service.requestRefund(null, EVIDENCE)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> service.requestRefund(LLM_ORDER_ID, null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    @Nested
    @DisplayName("resendUnanswered")
    class Resend {

        private AiCreditOrderEntity requested(LocalDateTime requestedAt) {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(AiCreditRefundStatus.REQUESTED);
            order.setRefundEventId(UUID.randomUUID());
            order.setRefundRequestedAt(requestedAt);
            order.setLlmOrderStatus("CLOSED_UNDELIVERED");
            return order;
        }

        @Test
        @DisplayName("an unanswered request is sent again with a new event id")
        void resendsWithNewEventId() {
            AiCreditOrderEntity order = requested(LocalDateTime.now().minusHours(2));
            UUID previous = order.getRefundEventId();
            when(repository.findByRefundStatusAndRefundRequestedAtLessThanEqual(eq(AiCreditRefundStatus.REQUESTED),
                    any())).thenReturn(List.of(order));
            when(repository.findById(9L)).thenReturn(Optional.of(order));

            assertThat(service.resendUnanswered()).isEqualTo(1);

            assertThat(order.getRefundEventId()).isNotEqualTo(previous);
            assertThat(order.getRefundRequestedAt()).isAfter(LocalDateTime.now().minusMinutes(1));
            PurchaseRefundRequestedPayloadDto command = sentCommand(order.getRefundEventId());
            assertThat(command.llmOrderStatus()).isEqualTo("CLOSED_UNDELIVERED");
            assertThat(order.getRefundStatus()).isEqualTo(AiCreditRefundStatus.REQUESTED);
        }

        @Test
        @DisplayName("the cutoff is now minus the reply timeout")
        void cutoffUsesReplyTimeout() {
            ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
            when(repository.findByRefundStatusAndRefundRequestedAtLessThanEqual(eq(AiCreditRefundStatus.REQUESTED),
                    cutoff.capture())).thenReturn(List.of());
            LocalDateTime before = LocalDateTime.now();

            assertThat(service.resendUnanswered()).isZero();

            assertThat(cutoff.getValue()).isBetween(before.minusHours(1).minusSeconds(1),
                    LocalDateTime.now().minusHours(1).plusSeconds(1));
        }

        @Test
        @DisplayName("flag off: nothing is resent, nothing is read")
        void flagOff() {
            properties.getRefund().setEnabled(false);

            assertThat(service.resendUnanswered()).isZero();
            verifyNoInteractions(repository, refundClient);
        }

        @Test
        @DisplayName("an answer that arrived meanwhile wins: the order is skipped")
        void answeredMeanwhile_isSkipped() {
            AiCreditOrderEntity listed = requested(LocalDateTime.now().minusHours(2));
            AiCreditOrderEntity current = requested(LocalDateTime.now().minusHours(2));
            current.setRefundStatus(AiCreditRefundStatus.REFUNDED);
            when(repository.findByRefundStatusAndRefundRequestedAtLessThanEqual(eq(AiCreditRefundStatus.REQUESTED),
                    any())).thenReturn(List.of(listed));
            when(repository.findById(9L)).thenReturn(Optional.of(current));

            assertThat(service.resendUnanswered()).isZero();
            verifyNoInteractions(refundClient);
        }

        @Test
        @DisplayName("a request resent meanwhile by another instance is skipped")
        void resentMeanwhile_isSkipped() {
            AiCreditOrderEntity listed = requested(LocalDateTime.now().minusHours(2));
            AiCreditOrderEntity current = requested(LocalDateTime.now());
            when(repository.findByRefundStatusAndRefundRequestedAtLessThanEqual(eq(AiCreditRefundStatus.REQUESTED),
                    any())).thenReturn(List.of(listed));
            when(repository.findById(9L)).thenReturn(Optional.of(current));

            assertThat(service.resendUnanswered()).isZero();
            verifyNoInteractions(refundClient);
        }

        @Test
        @DisplayName("an order that vanished is skipped")
        void vanished_isSkipped() {
            AiCreditOrderEntity listed = requested(LocalDateTime.now().minusHours(2));
            when(repository.findByRefundStatusAndRefundRequestedAtLessThanEqual(eq(AiCreditRefundStatus.REQUESTED),
                    any())).thenReturn(List.of(listed));
            when(repository.findById(9L)).thenReturn(Optional.empty());

            assertThat(service.resendUnanswered()).isZero();
        }

        @Test
        @DisplayName("a request whose charge got lost cannot be resent and is left alone")
        void lostCharge_isNotResent() {
            AiCreditOrderEntity order = requested(LocalDateTime.now().minusHours(2));
            order.setChargedAmount(null);
            when(repository.findByRefundStatusAndRefundRequestedAtLessThanEqual(eq(AiCreditRefundStatus.REQUESTED),
                    any())).thenReturn(List.of(order));
            when(repository.findById(9L)).thenReturn(Optional.of(order));

            assertThat(service.resendUnanswered()).isZero();
            verifyNoInteractions(refundClient);
            assertThat(order.getRefundStatus()).isEqualTo(AiCreditRefundStatus.REQUESTED);
        }

        @Test
        @DisplayName("one failing resend does not stop the others")
        void failureIsIsolated() {
            AiCreditOrderEntity first = requested(LocalDateTime.now().minusHours(2));
            AiCreditOrderEntity second = requested(LocalDateTime.now().minusHours(3));
            second.setId(10L);
            when(repository.findByRefundStatusAndRefundRequestedAtLessThanEqual(eq(AiCreditRefundStatus.REQUESTED),
                    any())).thenReturn(List.of(first, second));
            when(repository.findById(9L)).thenReturn(Optional.of(first));
            when(repository.findById(10L)).thenReturn(Optional.of(second));
            doThrow(new IllegalStateException("outbox down")).when(refundClient)
                    .requestRefund(eq(ORG_ID), eq(9L), any(), any());

            assertThat(service.resendUnanswered()).isEqualTo(1);
            verify(refundClient, times(2)).requestRefund(eq(ORG_ID), anyLong(), any(), any());
        }
    }

    @Nested
    @DisplayName("resolveAnswer")
    class Resolve {

        @Test
        @DisplayName("by correlation id first")
        void byCorrelation() {
            AiCreditOrderEntity order = charged();
            UUID eventId = UUID.randomUUID();
            when(repository.findByRefundEventId(eventId)).thenReturn(Optional.of(order));

            assertThat(service.resolveAnswer(eventId.toString(), HOLD_ORDER_ID, HOLD_ID)).contains(order);
            verify(repository, never()).findFirstByHoldOrderIdAndHoldId(any(), any());
        }

        @Test
        @DisplayName("falls back to the hold when the correlation is unknown")
        void fallsBackToHold() {
            AiCreditOrderEntity order = charged();
            UUID eventId = UUID.randomUUID();
            when(repository.findByRefundEventId(eventId)).thenReturn(Optional.empty());
            when(repository.findFirstByHoldOrderIdAndHoldId(HOLD_ORDER_ID, HOLD_ID)).thenReturn(Optional.of(order));

            assertThat(service.resolveAnswer(eventId.toString(), HOLD_ORDER_ID, HOLD_ID)).contains(order);
        }

        @ParameterizedTest(name = "correlation \"{0}\": hold fallback")
        @NullSource
        @ValueSource(strings = {"", "not-a-uuid"})
        @DisplayName("a missing or malformed correlation goes straight to the hold")
        void malformedCorrelation(String correlation) {
            AiCreditOrderEntity order = charged();
            when(repository.findFirstByHoldOrderIdAndHoldId(HOLD_ORDER_ID, HOLD_ID)).thenReturn(Optional.of(order));

            assertThat(service.resolveAnswer(correlation, " " + HOLD_ORDER_ID + " ", HOLD_ID)).contains(order);
            verify(repository, never()).findByRefundEventId(any());
        }

        @Test
        @DisplayName("nothing without a correlation and a complete hold")
        void nothingToResolve() {
            assertThat(service.resolveAnswer(null, HOLD_ORDER_ID, null)).isEmpty();
            assertThat(service.resolveAnswer(null, " ", HOLD_ID)).isEmpty();
            verify(repository, never()).findFirstByHoldOrderIdAndHoldId(any(), any());
        }
    }

    @Nested
    @DisplayName("applyRefunded")
    class Refunded {

        private PurchaseRefundedPayloadDto answer(String amount) {
            return new PurchaseRefundedPayloadDto(UUID.randomUUID().toString(), HOLD_ORDER_ID, HOLD_ID, STUDENT,
                    COURSE, new BigDecimal(amount), "rev-1", "orig-1");
        }

        @Test
        @DisplayName("marks the order REFUNDED with both ledger entries")
        void marksRefunded() {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(AiCreditRefundStatus.REQUESTED);

            service.applyRefunded(order, answer("250.00"));

            assertThat(order.getRefundStatus()).isEqualTo(AiCreditRefundStatus.REFUNDED);
            assertThat(order.getRefundReversalEntryId()).isEqualTo("rev-1");
            assertThat(order.getRefundOriginalEntryId()).isEqualTo("orig-1");
            assertThat(order.getRefundResolvedAt()).isNotNull();
            assertThat(order.getRefundRejectionReason()).isNull();
            verify(repository).save(order);
        }

        @Test
        @DisplayName("a repeated answer changes nothing")
        void repeated_isNoOp() {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(AiCreditRefundStatus.REFUNDED);
            order.setRefundReversalEntryId("rev-original");

            service.applyRefunded(order, answer("250.00"));

            assertThat(order.getRefundReversalEntryId()).isEqualTo("rev-original");
            verify(repository, never()).save(any());
        }

        @ParameterizedTest(name = "refund {0}: still refunded")
        @EnumSource(value = AiCreditRefundStatus.class, names = {"CLOSURE_REQUIRED", "REJECTED"})
        @DisplayName("the coins are back whatever the state, so the order ends REFUNDED")
        void anyState_endsRefunded(AiCreditRefundStatus status) {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(status);
            order.setRefundRejectionReason("ACCOUNT_INACTIVE");

            service.applyRefunded(order, answer("250.00"));

            assertThat(order.getRefundStatus()).isEqualTo(AiCreditRefundStatus.REFUNDED);
            assertThat(order.getRefundRejectionReason()).isNull();
        }

        @Test
        @DisplayName("a different amount is still applied (Accounting's ledger rules)")
        void differentAmount_isApplied() {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(AiCreditRefundStatus.REQUESTED);

            service.applyRefunded(order, answer("200.00"));

            assertThat(order.getRefundStatus()).isEqualTo(AiCreditRefundStatus.REFUNDED);
        }

        @Test
        @DisplayName("a delivery still pending is stopped")
        void stopsDelivery() {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(AiCreditRefundStatus.REQUESTED);
            order.setDeliveryStatus(AiCreditDeliveryStatus.PENDING);
            order.setNextAttemptAt(LocalDateTime.now());

            service.applyRefunded(order, answer("250.00"));

            assertThat(order.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.FAILED);
            assertThat(order.getNextAttemptAt()).isNull();
        }
    }

    @Nested
    @DisplayName("applyRejected")
    class Rejected {

        private PurchaseRefundRejectedPayloadDto answer(String reason) {
            return new PurchaseRefundRejectedPayloadDto(UUID.randomUUID().toString(), HOLD_ORDER_ID, HOLD_ID, reason);
        }

        @ParameterizedTest(name = "{0}: REJECTED for review")
        @ValueSource(strings = {"HOLD_NOT_FOUND", "HOLD_NOT_COMMITTED", "HOLD_NOT_REFUNDABLE", "ORDER_HOLD_MISMATCH",
                "AMOUNT_MISMATCH", "INVALID_AMOUNT", "INVALID_REASON", "INVALID_LLM_ORDER_STATUS",
                "ACCOUNT_NOT_FOUND", "ACCOUNT_INACTIVE"})
        @DisplayName("every reason is definitive: the order is REJECTED and kept for review")
        void everyReason(String reason) {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(AiCreditRefundStatus.REQUESTED);

            service.applyRejected(order, answer(reason));

            assertThat(order.getRefundStatus()).isEqualTo(AiCreditRefundStatus.REJECTED);
            assertThat(order.getRefundRejectionReason()).isEqualTo(reason);
            assertThat(order.getRefundResolvedAt()).isNotNull();
            verify(repository).save(order);
        }

        @ParameterizedTest(name = "refund {0}: rejection ignored")
        @EnumSource(value = AiCreditRefundStatus.class, names = {"REFUNDED", "REJECTED", "CLOSURE_REQUIRED"})
        @DisplayName("a rejection only applies while a request is waiting")
        void onlyWhileRequested(AiCreditRefundStatus status) {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(status);

            service.applyRejected(order, answer("HOLD_NOT_FOUND"));

            assertThat(order.getRefundStatus()).isEqualTo(status);
            verify(repository, never()).save(any());
        }

        @Test
        @DisplayName("an unexpectedly long reason is cut to its column")
        void longReason_isCut() {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(AiCreditRefundStatus.REQUESTED);

            service.applyRejected(order, answer("X".repeat(80)));

            assertThat(order.getRefundRejectionReason()).hasSize(AiCreditOrderEntity.REFUND_CODE_LENGTH);
        }

        @Test
        @DisplayName("a missing reason is kept as missing")
        void missingReason() {
            AiCreditOrderEntity order = charged();
            order.setRefundStatus(AiCreditRefundStatus.REQUESTED);

            service.applyRejected(order, answer(null));

            assertThat(order.getRefundStatus()).isEqualTo(AiCreditRefundStatus.REJECTED);
            assertThat(order.getRefundRejectionReason()).isNull();
        }
    }

    @Nested
    @DisplayName("commandOf")
    class CommandOf {

        @Test
        @DisplayName("builds the command from the recorded charge")
        void builds() {
            assertThat(AiCreditRefundServiceImpl.commandOf(charged())).isPresent();
        }

        @Test
        @DisplayName("nothing with an amount of three decimals")
        void threeDecimals() {
            AiCreditOrderEntity order = charged();
            order.setChargedAmount(new BigDecimal("1.005"));

            assertThat(AiCreditRefundServiceImpl.commandOf(order)).isEmpty();
        }

        @Test
        @DisplayName("nothing with a student id longer than 36 characters")
        void longStudent() {
            AiCreditOrderEntity order = charged();
            order.setStudentId("s".repeat(37));

            assertThat(AiCreditRefundServiceImpl.commandOf(order)).isEmpty();
        }
    }
}
