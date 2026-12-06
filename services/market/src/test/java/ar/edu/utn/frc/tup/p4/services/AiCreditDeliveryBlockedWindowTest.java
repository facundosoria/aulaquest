package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.LlmCreditMarketClient;
import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderDto;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.LlmCreditMarketException;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.models.AiCreditCharge;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditSourceType;
import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.AiCreditOrderServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * tpi-market#375 prerequisites in the delivery path: {@code delivery_blocked}
 * waits its own window instead of the normal retries, a definitive failure
 * leaves the order for LLM's closure, the charge is recorded for a later
 * refund, and no delivery runs once a refund was requested.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AiCreditOrderServiceImpl: delivery_blocked window, closure marker and charge")
class AiCreditDeliveryBlockedWindowTest {

    private static final UUID ORG_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String COURSE_ID = "course-ai-101";
    private static final UUID LLM_ORDER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID RESERVATION_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final String HOLD_ID = "5b0b5f8e-35a3-4a43-bf63-3a3c1f0e4b11";
    private static final Duration INITIAL_DELAY = Duration.ofSeconds(5);
    private static final Duration WINDOW = Duration.ofHours(72);
    private static final Duration MAX_DELAY = Duration.ofHours(1);

    @Mock
    private AiCreditOrderRepository repository;

    @Mock
    private LlmCreditMarketClient llmClient;

    @Mock
    private PlatformTransactionManager transactionManager;

    private AiCreditOrderServiceImpl service;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.getRetry().setInitialDelay(INITIAL_DELAY);
        properties.getRetry().setMaxAttempts(3);
        properties.getRetry().setDeliveryBlockedWindow(WINDOW);
        properties.getRetry().setDeliveryBlockedMaxDelay(MAX_DELAY);
        service = new AiCreditOrderServiceImpl(repository, llmClient, properties,
                new TransactionTemplate(transactionManager));
        lenient().when(repository.save(any(AiCreditOrderEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private AiCreditOrderEntity order(int attempts) {
        return AiCreditOrderEntity.builder()
                .id(1L)
                .organizationId(ORG_ID)
                .courseId(COURSE_ID)
                .studentId("11111111-1111-1111-1111-111111111111")
                .llmOrderId(LLM_ORDER_ID)
                .sourceType(AiCreditSourceType.ORDER)
                .sourceId("7")
                .offerRef("42")
                .creditsQuantity(50)
                .reservationId(RESERVATION_ID)
                .reservationStatus(AiCreditReservationStatus.RESERVED)
                .deliveryStatus(AiCreditDeliveryStatus.PENDING)
                .holdId(HOLD_ID)
                .attempts(attempts)
                .build();
    }

    private void stub(AiCreditOrderEntity entity) {
        lenient().when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        lenient().when(repository.findById(1L)).thenReturn(Optional.of(entity));
    }

    private void deliveryFails(String code, boolean retryable, boolean outcomeUnknown) {
        when(llmClient.deliver(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID))
                .thenThrow(new LlmCreditMarketException(code, code, 409, retryable, outcomeUnknown));
    }

    private static LlmOrderDto delivered() {
        return new LlmOrderDto("b8-candidate-2", LLM_ORDER_ID, RESERVATION_ID, null, ORG_ID, COURSE_ID,
                UUID.randomUUID(), 50, "DELIVERED", "DELIVERED", null, 1L, null);
    }

    @Nested
    @DisplayName("delivery_blocked")
    class Blocked {

        @Test
        @DisplayName("first blocked answer: starts the window, stays PENDING and does not count as an attempt")
        void firstBlockedAnswer_startsWindowWithoutCountingAnAttempt() {
            AiCreditOrderEntity entity = order(0);
            stub(entity);
            deliveryFails("delivery_blocked", false, false);
            LocalDateTime before = LocalDateTime.now();

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.PENDING);
            assertThat(entity.getAttempts()).isZero();
            assertThat(entity.getDeliveryBlockedSince()).isAfterOrEqualTo(before);
            assertThat(entity.getLastErrorCode()).isEqualTo("delivery_blocked");
            assertThat(entity.getNextAttemptAt())
                    .isCloseTo(entity.getDeliveryBlockedSince().plus(INITIAL_DELAY), within(Duration.ofSeconds(2)));
            assertThat(entity.getRefundStatus()).isNull();
        }

        @Test
        @DisplayName("blocked with attempts already at the normal limit still keeps waiting")
        void blockedAtNormalAttemptLimit_keepsWaiting() {
            AiCreditOrderEntity entity = order(2);
            entity.setDeliveryBlockedSince(LocalDateTime.now().minusMinutes(10));
            stub(entity);
            deliveryFails("delivery_blocked", false, false);

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.PENDING);
            assertThat(entity.getAttempts()).isEqualTo(2);
            assertThat(entity.getRefundStatus()).isNull();
        }

        @Test
        @DisplayName("the window start never restarts on later blocked answers")
        void laterBlockedAnswer_keepsTheFirstBlockedMoment() {
            LocalDateTime since = LocalDateTime.now().minusHours(5);
            AiCreditOrderEntity entity = order(0);
            entity.setDeliveryBlockedSince(since);
            stub(entity);
            deliveryFails("delivery_blocked", false, false);

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getDeliveryBlockedSince()).isEqualTo(since);
        }

        @Test
        @DisplayName("the gap grows with the time already blocked")
        void gapGrowsWithTimeBlocked() {
            AiCreditOrderEntity entity = order(0);
            entity.setDeliveryBlockedSince(LocalDateTime.now().minusMinutes(20));
            stub(entity);
            deliveryFails("delivery_blocked", false, false);
            LocalDateTime before = LocalDateTime.now();

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getNextAttemptAt())
                    .isCloseTo(before.plusMinutes(20), within(Duration.ofSeconds(5)));
        }

        @Test
        @DisplayName("the gap is capped at the blocked max delay")
        void gapIsCappedAtMaxDelay() {
            AiCreditOrderEntity entity = order(0);
            entity.setDeliveryBlockedSince(LocalDateTime.now().minusHours(30));
            stub(entity);
            deliveryFails("delivery_blocked", false, false);
            LocalDateTime before = LocalDateTime.now();

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getNextAttemptAt()).isCloseTo(before.plus(MAX_DELAY), within(Duration.ofSeconds(5)));
        }

        @Test
        @DisplayName("the last attempt lands at the end of the window, never after it")
        void lastAttemptLandsAtWindowEnd() {
            LocalDateTime since = LocalDateTime.now().minusHours(71).minusMinutes(45);
            AiCreditOrderEntity entity = order(0);
            entity.setDeliveryBlockedSince(since);
            stub(entity);
            deliveryFails("delivery_blocked", false, false);

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.PENDING);
            assertThat(entity.getNextAttemptAt()).isEqualTo(since.plus(WINDOW));
        }

        @Test
        @DisplayName("window ran out: FAILED, no next attempt, left for LLM's closure")
        void windowRanOut_givesUpAndRequiresClosure() {
            AiCreditOrderEntity entity = order(0);
            entity.setDeliveryBlockedSince(LocalDateTime.now().minusHours(73));
            stub(entity);
            deliveryFails("delivery_blocked", false, false);

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.FAILED);
            assertThat(entity.getNextAttemptAt()).isNull();
            assertThat(entity.getRefundStatus()).isEqualTo(AiCreditRefundStatus.CLOSURE_REQUIRED);
            assertThat(entity.getAttempts()).isZero();
        }

        @Test
        @DisplayName("window exactly reached counts as ran out")
        void windowExactlyReached_givesUp() {
            AiCreditOrderEntity entity = order(0);
            entity.setDeliveryBlockedSince(LocalDateTime.now().minus(WINDOW).minusSeconds(1));
            stub(entity);
            deliveryFails("delivery_blocked", false, false);

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getRefundStatus()).isEqualTo(AiCreditRefundStatus.CLOSURE_REQUIRED);
        }

        @Test
        @DisplayName("a blocked order that is finally delivered drops nothing but its error")
        void blockedThenDelivered() {
            AiCreditOrderEntity entity = order(0);
            entity.setDeliveryBlockedSince(LocalDateTime.now().minusHours(3));
            entity.setLastErrorCode("delivery_blocked");
            stub(entity);
            when(llmClient.deliver(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID)).thenReturn(delivered());

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.DELIVERED);
            assertThat(entity.getLastErrorCode()).isNull();
            assertThat(entity.getRefundStatus()).isNull();
        }
    }

    @Nested
    @DisplayName("other failures")
    class OtherFailures {

        @ParameterizedTest(name = "{0}: closure required at once")
        @ValueSource(strings = {"order_state_conflict", "payment_released", "order_closed", "reservation_mismatch"})
        @DisplayName("a definitive LLM error gives up at once and requires LLM's closure")
        void definitiveError_givesUpAndRequiresClosure(String code) {
            AiCreditOrderEntity entity = order(0);
            stub(entity);
            deliveryFails(code, false, false);

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.FAILED);
            assertThat(entity.getRefundStatus()).isEqualTo(AiCreditRefundStatus.CLOSURE_REQUIRED);
            assertThat(entity.getAttempts()).isEqualTo(1);
            assertThat(entity.getLastErrorCode()).isEqualTo(code);
            assertThat(entity.getNextAttemptAt()).isNull();
        }

        @Test
        @DisplayName("transient failures exhausted: FAILED for manual reconciliation, no refund candidate")
        void transientExhausted_isNoRefundCandidate() {
            AiCreditOrderEntity entity = order(2);
            stub(entity);
            deliveryFails("credit_market_unavailable", true, true);

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.FAILED);
            assertThat(entity.getRefundStatus()).isNull();
            assertThat(entity.getAttempts()).isEqualTo(3);
        }

        @ParameterizedTest(name = "{0} exhausted: no refund candidate")
        @ValueSource(strings = {"payment_held", "payment_unverifiable"})
        @DisplayName("payment checks exhausted: FAILED without closure, LLM may still deliver")
        void paymentChecksExhausted_isNoRefundCandidate(String code) {
            AiCreditOrderEntity entity = order(2);
            stub(entity);
            deliveryFails(code, false, false);

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.FAILED);
            assertThat(entity.getRefundStatus()).isNull();
        }

        @Test
        @DisplayName("a missing service token stays a normal retry")
        void serviceTokenUnavailable_isANormalRetry() {
            AiCreditOrderEntity entity = order(0);
            stub(entity);
            when(llmClient.deliver(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID))
                    .thenThrow(new ServiceTokenUnavailableException("no token"));

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.PENDING);
            assertThat(entity.getAttempts()).isEqualTo(1);
            assertThat(entity.getDeliveryBlockedSince()).isNull();
        }

        @Test
        @DisplayName("giving up keeps an earlier refund state (a rejected refund stays rejected)")
        void givingUp_keepsEarlierRefundState() {
            AiCreditOrderEntity entity = order(0);
            entity.setRefundStatus(AiCreditRefundStatus.REJECTED);
            stub(entity);
            deliveryFails("order_state_conflict", false, false);

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getRefundStatus()).isEqualTo(AiCreditRefundStatus.REJECTED);
        }

        @Test
        @DisplayName("already_delivered clears a pending closure: the student got the credits")
        void alreadyDelivered_clearsPendingClosure() {
            AiCreditOrderEntity entity = order(0);
            entity.setRefundStatus(AiCreditRefundStatus.CLOSURE_REQUIRED);
            stub(entity);
            deliveryFails("already_delivered", false, false);

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.DELIVERED);
            assertThat(entity.getReservationStatus()).isEqualTo(AiCreditReservationStatus.DELIVERED);
            assertThat(entity.getRefundStatus()).isNull();
        }

        @Test
        @DisplayName("a successful delivery clears a pending closure")
        void delivered_clearsPendingClosure() {
            AiCreditOrderEntity entity = order(0);
            entity.setRefundStatus(AiCreditRefundStatus.CLOSURE_REQUIRED);
            stub(entity);
            when(llmClient.deliver(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID)).thenReturn(delivered());

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            assertThat(entity.getRefundStatus()).isNull();
        }
    }

    @Nested
    @DisplayName("refund guard")
    class RefundGuard {

        @ParameterizedTest(name = "refund {0}: no delivery")
        @EnumSource(value = AiCreditRefundStatus.class, names = {"REQUESTED", "REFUNDED"})
        @DisplayName("no delivery is attempted once a refund is requested or done")
        void requestDelivery_skippedWhileRefundInProgressOrDone(AiCreditRefundStatus status) {
            AiCreditOrderEntity entity = order(0);
            entity.setDeliveryStatus(AiCreditDeliveryStatus.FAILED);
            entity.setRefundStatus(status);
            stub(entity);

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            verifyNoInteractions(llmClient);
            assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.FAILED);
            verify(repository, never()).save(any());
        }

        @ParameterizedTest(name = "refund {0}: delivery still allowed")
        @EnumSource(value = AiCreditRefundStatus.class, names = {"CLOSURE_REQUIRED", "REJECTED"})
        @DisplayName("an order waiting for closure or with a rejected refund can still be delivered")
        void requestDelivery_allowedBeforeARefund(AiCreditRefundStatus status) {
            AiCreditOrderEntity entity = order(0);
            entity.setRefundStatus(status);
            stub(entity);
            when(llmClient.deliver(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID)).thenReturn(delivered());

            service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

            verify(llmClient).deliver(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID);
            assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.DELIVERED);
        }

        @ParameterizedTest(name = "refund {0}: nothing scheduled")
        @EnumSource(value = AiCreditRefundStatus.class, names = {"REQUESTED", "REFUNDED"})
        @DisplayName("scheduleDelivery leaves an order alone once its refund is requested or done")
        void scheduleDelivery_skippedWhileRefundInProgressOrDone(AiCreditRefundStatus status) {
            AiCreditOrderEntity entity = order(0);
            entity.setDeliveryStatus(AiCreditDeliveryStatus.FAILED);
            entity.setRefundStatus(status);
            stub(entity);

            service.scheduleDelivery(LLM_ORDER_ID, HOLD_ID, new AiCreditCharge("x", BigDecimal.TEN));

            assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.FAILED);
            assertThat(entity.getHoldOrderId()).isNull();
            verify(repository, never()).save(any());
        }
    }

    @Nested
    @DisplayName("charge recording")
    class ChargeRecording {

        @Test
        @DisplayName("scheduleDelivery records the hold order id and the debit")
        void scheduleDelivery_recordsCharge() {
            AiCreditOrderEntity entity = order(0);
            entity.setDeliveryStatus(AiCreditDeliveryStatus.NOT_REQUESTED);
            stub(entity);
            String holdOrderId = UUID.randomUUID().toString();

            service.scheduleDelivery(LLM_ORDER_ID, HOLD_ID, new AiCreditCharge(holdOrderId, new BigDecimal("250.00")));

            assertThat(entity.getHoldOrderId()).isEqualTo(holdOrderId);
            assertThat(entity.getChargedAmount()).isEqualByComparingTo("250.00");
            assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.PENDING);
            verifyNoInteractions(llmClient);
        }

        @Test
        @DisplayName("scheduleDelivery without a charge keeps what was recorded before")
        void scheduleDelivery_withoutCharge_keepsPreviousCharge() {
            AiCreditOrderEntity entity = order(0);
            entity.setHoldOrderId("previous");
            entity.setChargedAmount(new BigDecimal("80.00"));
            stub(entity);

            service.scheduleDelivery(LLM_ORDER_ID, HOLD_ID, null);

            assertThat(entity.getHoldOrderId()).isEqualTo("previous");
            assertThat(entity.getChargedAmount()).isEqualByComparingTo("80.00");
        }

        @Test
        @DisplayName("scheduleDelivery of a delivered order records nothing")
        void scheduleDelivery_delivered_recordsNothing() {
            AiCreditOrderEntity entity = order(0);
            entity.setDeliveryStatus(AiCreditDeliveryStatus.DELIVERED);
            stub(entity);

            service.scheduleDelivery(LLM_ORDER_ID, HOLD_ID, new AiCreditCharge("x", BigDecimal.ONE));

            assertThat(entity.getHoldOrderId()).isNull();
            verify(repository, never()).save(any());
        }

        @Test
        @DisplayName("scheduleDelivery of an unknown order does nothing")
        void scheduleDelivery_unknown_doesNothing() {
            when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.empty());

            service.scheduleDelivery(LLM_ORDER_ID, HOLD_ID, new AiCreditCharge("x", BigDecimal.ONE));

            verify(repository, never()).save(any());
        }
    }
}
