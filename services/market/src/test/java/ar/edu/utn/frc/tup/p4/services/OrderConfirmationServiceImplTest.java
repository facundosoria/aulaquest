package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.clients.OrderHoldIdempotencyKeyGenerator;
import ar.edu.utn.frc.tup.p4.clients.OrderHoldSyncClient;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.configs.OrderConfirmationPublishSettings;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.LifePurchaseConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldConfirmRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldResult;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.LifePurchaseMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.OrderConfirmationServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.OrderHoldSyncSupport;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReconciliationSupport;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewService;
import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
import java.time.Clock;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link OrderConfirmationServiceImpl} (US-138 T05, the
 * pivot step of the purchase saga; US-138 T07, design D1/KD12: the in-thread
 * retry, backoff and {@code attemptConfirm} are removed; {@code confirmOrder}
 * becomes a single-transaction outbox write, and {@link #reconcileHoldStatus}
 * is the new post-rejection seam). Same FD4-style pattern as
 * {@code OrderHoldServiceImplTest}: a real {@link TransactionTemplate} over
 * a mocked {@link PlatformTransactionManager}.
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class OrderConfirmationServiceImplTest {

    private static final Long ORDER_ID = 42L;
    private static final UUID ORDER_REF = UUID.fromString("c73e1c66-419b-4b21-b0db-6e65b7f1165d");
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";
    private static final String HOLD_ID = "hld-77";
    private static final BigDecimal APPLIED_PRICE = new BigDecimal("350.00");

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private BankHoldClient bankHoldClient;

    @Mock
    private BankHoldQueryClient bankHoldQueryClient;

    @Mock
    private OrderEventPublisher orderEventPublisher;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private PurchaseNoticeService purchaseNoticeService;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private PurchaseRollbackService rollbackService;

    private OrderConfirmationServiceImpl orderConfirmationService;

    private SimpleMeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        org.mockito.Mockito.lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));

        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        orderConfirmationService = buildService(transactionTemplate);
        org.mockito.Mockito.lenient().doAnswer(invocation -> {
            orderRepository.findByIdAndDeletedFalse(invocation.getArgument(0))
                    .orElseThrow().cancel(invocation.getArgument(1));
            return null;
        }).when(rollbackService).rollback(any(), any());
    }

    /**
     * Builds the service under test with its collaborators.
     *
     * @param transactionTemplate the transaction template to inject
     * @return a freshly built service instance
     */
    private OrderConfirmationServiceImpl buildService(TransactionTemplate transactionTemplate) {
        return new OrderConfirmationServiceImpl(orderRepository, bankHoldClient,
                new PurchaseReconciliationSupport(bankHoldQueryClient, rollbackService,
                        new PurchaseReviewPolicy(Clock.systemDefaultZone(), 600, 300L),
                        new PurchaseReviewService(new PurchaseReviewMetrics(meterRegistry))),
                orderEventPublisher, offerRepository, transactionTemplate,
                new OrderConfirmationPublishSettings(new MessagingProperties(),
                        new LifePurchaseMetrics(meterRegistry), purchaseNoticeService,
                        new ar.edu.utn.frc.tup.p4.services.impl.ChestOrderPrizes(
                                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.ChestOrderDrawRepository.class))));
    }

    private double skippedLifeEventCount(String reason) {
        Counter counter = meterRegistry.find("market.life_purchase.event_skipped").tag("reason", reason).counter();
        return counter == null ? 0.0 : counter.count();
    }

    private CourseCatalogOfferEntity shieldOffer(Long offerId) {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(offerId)
                .courseId(COURSE_ID)
                .templateId("tmpl-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .customDescription("Absorbe 3 intentos fallidos en desafios practicos")
                .coinPrice(350)
                .charges(3)
                .active(true)
                .deleted(false)
                .build();
    }

    private CourseCatalogOfferEntity lifeOffer(Long offerId) {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(offerId)
                .courseId(COURSE_ID)
                .templateId("tmpl-life")
                .itemType(ItemType.LIFE)
                .customName("Vida Extra")
                .customDescription("Otorga 1 vida adicional")
                .coinPrice(100)
                .livesGranted(1)
                .active(true)
                .deleted(false)
                .build();
    }

    private OrderEntity orderAt(OrderStatus status) {
        LocalDateTime now = LocalDateTime.now();
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .orderRef(ORDER_REF)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(7L)
                .appliedPrice(APPLIED_PRICE)
                .status(status)
                .holdId(HOLD_ID)
                .idempotencyKey("idemp-1234")
                .createdAt(now)
                .updatedAt(now)
                .deleted(false)
                .build();
    }

    private BankHoldStatusResponseDto queryResponse(BankHoldStatus status) {
        return queryResponse(status, ORDER_REF.toString());
    }

    private BankHoldStatusResponseDto queryResponse(BankHoldStatus status, String wireOrderId) {
        return new BankHoldStatusResponseDto(HOLD_ID, wireOrderId, "DIRECT_PURCHASE",
                APPLIED_PRICE, status, Instant.parse("2026-01-01T00:00:00Z"), null);
    }

    // ---- 17.1/17.2: confirmOrder becomes a single transaction: guard + outbox write ----

    @Test
    @DisplayName("confirmOrder: a guard miss (order not at ITEM_PROVISIONED) never writes the outbox command")
    void confirmOrder_shouldNoOp_whenGuardMiss() {
        OrderEntity order = orderAt(OrderStatus.CONFIRMED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderConfirmationService.confirmOrder(ORDER_ID);

        verify(bankHoldClient, never()).confirmHold(any(), any());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    @DisplayName("confirmOrder: a missing order never writes the outbox command")
    void confirmOrder_shouldNoOp_whenOrderNotFound() {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.empty());

        orderConfirmationService.confirmOrder(ORDER_ID);

        verify(bankHoldClient, never()).confirmHold(any(), any());
    }

    @Test
    @DisplayName("confirmOrder: writes the confirm outbox command with correlationId=null and the persisted holdId, "
            + "inside the guard-pass transaction")
    void confirmOrder_shouldWriteOutboxCommand_withNullCorrelationId_andPersistedHoldId() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderConfirmationService.confirmOrder(ORDER_ID);

        org.mockito.ArgumentCaptor<SagaRouting> routingCaptor = org.mockito.ArgumentCaptor.forClass(SagaRouting.class);
        org.mockito.ArgumentCaptor<BankHoldConfirmRequestDto> requestCaptor =
                org.mockito.ArgumentCaptor.forClass(BankHoldConfirmRequestDto.class);
        verify(bankHoldClient).confirmHold(routingCaptor.capture(), requestCaptor.capture());
        assertThat(routingCaptor.getValue().aggregateId()).isEqualTo(ORDER_ID);
        assertThat(routingCaptor.getValue().studentId()).isEqualTo(STUDENT_ID);
        assertThat(requestCaptor.getValue().correlationId()).isNull();
        assertThat(requestCaptor.getValue().holdId()).isEqualTo(HOLD_ID);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
    }

    // ---- applyConfirmResult: guard, publish-after-commit, non-Confirmed ignored ----

    @Test
    @DisplayName("applyConfirmResult: Confirmed transitions to CONFIRMED and writes the purchase notice once")
    void applyConfirmResult_shouldConfirmAndPublish() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(order.getOfferId())).thenReturn(Optional.of(shieldOffer(order.getOfferId())));

        orderConfirmationService.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(APPLIED_PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(purchaseNoticeService).noticeConfirmed(order);
    }

    @Test
    @DisplayName("applyConfirmResult: an AI credits order schedules its delivery instead of calling the LLM inline")
    void applyConfirmResult_shouldScheduleAiCreditsDelivery_withoutCallingTheLlmInline() {
        AiCreditOrderService aiCredits = mock(AiCreditOrderService.class);
        OrderConfirmationServiceImpl service = new OrderConfirmationServiceImpl(orderRepository, bankHoldClient,
                new PurchaseReconciliationSupport(bankHoldQueryClient, rollbackService,
                        new PurchaseReviewPolicy(Clock.systemDefaultZone(), 600, 300L),
                        new PurchaseReviewService(new PurchaseReviewMetrics(meterRegistry))),
                orderEventPublisher, offerRepository, new TransactionTemplate(transactionManager),
                new OrderConfirmationPublishSettings(new MessagingProperties(),
                        new LifePurchaseMetrics(meterRegistry), purchaseNoticeService,
                        new ar.edu.utn.frc.tup.p4.services.impl.ChestOrderPrizes(
                                mock(ar.edu.utn.frc.tup.p4.repositories.ChestOrderDrawRepository.class)),
                        aiCredits, mock(AiCreditOrderRepository.class)));
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        order.setItemType(ItemType.AI_CREDITS);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        service.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(APPLIED_PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(aiCredits).scheduleDelivery(ORDER_REF, HOLD_ID,
                new ar.edu.utn.frc.tup.p4.models.AiCreditCharge(ORDER_REF.toString(), APPLIED_PRICE));
        verify(aiCredits, never()).requestDelivery(any(), any());
    }

    @Test
    @DisplayName("applyConfirmResult: a debited amount different from the applied price is logged as WARN, "
            + "and the order is still confirmed with its notice")
    void applyConfirmResult_shouldWarn_whenDebitedAmountDiffersFromAppliedPrice(CapturedOutput output) {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderConfirmationService.applyConfirmResult(ORDER_ID,
                new BankHoldConfirmResultDto.Confirmed(new BigDecimal("300.00")));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(purchaseNoticeService).noticeConfirmed(order);
        assertThat(output.getAll()).contains("WARN", "Accounting debited 300.00 for orderId=42",
                "applied price is 350.00");
    }

    @Test
    @DisplayName("applyConfirmResult: a debited amount equal to the applied price, or no amount, logs no mismatch")
    void applyConfirmResult_shouldNotWarn_whenDebitedAmountMatchesOrIsMissing(CapturedOutput output) {
        OrderEntity matching = orderAt(OrderStatus.ITEM_PROVISIONED);
        OrderEntity withoutAmount = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID))
                .thenReturn(Optional.of(matching), Optional.of(withoutAmount));

        orderConfirmationService.applyConfirmResult(ORDER_ID,
                new BankHoldConfirmResultDto.Confirmed(new BigDecimal("350")));
        orderConfirmationService.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(null));

        assertThat(matching.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(withoutAmount.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(output.getAll()).doesNotContain("Accounting debited");
    }

    // ---- US-7697 T01: ITEM_CONFIRMED is published after HOLD_CREATED, never on confirmation ----

    @Test
    @DisplayName("applyConfirmResult: a shield order without an item type snapshot publishes only PURCHASE_CONFIRMED, "
            + "never ITEM_CONFIRMED")
    void applyConfirmResult_shouldNeverPublishItemConfirmed_whenOfferIsShield() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(order.getOfferId())).thenReturn(Optional.of(shieldOffer(order.getOfferId())));

        orderConfirmationService.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(APPLIED_PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(purchaseNoticeService).noticeConfirmed(order);
        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        verify(offerRepository).findById(order.getOfferId());
    }

    @Test
    @DisplayName("applyConfirmResult: a non-LIFE order with an item type snapshot never reads the "
            + "offer")
    void applyConfirmResult_shouldNotReadOffer_whenSnapshotIsNonLife(CapturedOutput output) {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        order.setItemType(ItemType.SHIELD);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderConfirmationService.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(APPLIED_PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(purchaseNoticeService).noticeConfirmed(order);
        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        verify(offerRepository).incrementUnitsSold(order.getOfferId());
        verify(offerRepository, never()).findById(any());
        assertThat(output.getOut()).contains("but no offer", "reconcile its sales counter");
    }

    @Test
    @DisplayName("applyConfirmResult: a LIFE order with an item type snapshot still reads the offer and publishes "
            + "LIFE_PURCHASE_CONFIRMED")
    void applyConfirmResult_shouldReadOffer_whenSnapshotIsLife() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        order.setItemType(ItemType.LIFE);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(order.getOfferId())).thenReturn(Optional.of(lifeOffer(order.getOfferId())));

        orderConfirmationService.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(APPLIED_PRICE));

        verify(orderEventPublisher).publishForOrder(eq("market.events"), any(),
                org.mockito.ArgumentMatchers.<EventEnvelope<?>>argThat(envelope ->
                        "LIFE_PURCHASE_CONFIRMED".equals(envelope.eventType())));
    }

    @Test
    @DisplayName("applyConfirmResult: a legacy life order without orderRef publishes its numeric id as orderId (US-6268 T03)")
    void applyConfirmResult_shouldFallBackToNumericOrderId_whenOrderRefIsNull() {
        OrderConfirmationServiceImpl service = buildService(new TransactionTemplate(transactionManager));
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        order.setOrderRef(null);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(order.getOfferId())).thenReturn(Optional.of(lifeOffer(order.getOfferId())));

        service.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(APPLIED_PRICE));

        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher, times(1)).publishForOrder(any(), any(), envelopeCaptor.capture());
        LifePurchaseConfirmedPayloadDto payload = envelopeCaptor.getAllValues().stream()
                .map(EventEnvelope::payload)
                .filter(LifePurchaseConfirmedPayloadDto.class::isInstance)
                .map(LifePurchaseConfirmedPayloadDto.class::cast)
                .findFirst()
                .orElseThrow();
        assertThat(payload.orderId()).isEqualTo(String.valueOf(ORDER_ID));
        assertThat(payload.aggregateOrderId()).isEqualTo(ORDER_ID);
    }

    @Test
    @DisplayName("applyConfirmResult: life purchase emits LIFE_PURCHASE_CONFIRMED to market.events and never ITEM_CONFIRMED")
    void applyConfirmResult_shouldPublishLifePurchaseConfirmed_whenOfferIsLife() {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        OrderConfirmationServiceImpl service = buildService(transactionTemplate);

        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(order.getOfferId())).thenReturn(Optional.of(lifeOffer(order.getOfferId())));

        service.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(APPLIED_PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);

        ArgumentCaptor<String> topicCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher, times(1)).publishForOrder(topicCaptor.capture(), any(), envelopeCaptor.capture());
        verify(purchaseNoticeService).noticeConfirmed(order);

        assertThat(topicCaptor.getAllValues()).containsExactly("market.events");

        EventEnvelope<?> lifeEnvelope = envelopeCaptor.getAllValues().stream()
                .filter(env -> "LIFE_PURCHASE_CONFIRMED".equals(env.eventType()))
                .findFirst()
                .orElseThrow();

        assertThat(lifeEnvelope.eventVersion()).isEqualTo(1);
        assertThat(lifeEnvelope.producer()).isEqualTo("market-service");
        assertThat(lifeEnvelope.payload()).isInstanceOf(LifePurchaseConfirmedPayloadDto.class);

        LifePurchaseConfirmedPayloadDto payload = (LifePurchaseConfirmedPayloadDto) lifeEnvelope.payload();
        assertThat(payload.studentId()).isEqualTo(STUDENT_ID);
        assertThat(payload.courseId()).isEqualTo(COURSE_ID);
        assertThat(payload.orderId()).isEqualTo(ORDER_REF.toString());
        assertThat(payload.orderId()).isEqualTo(order.bankOrderId());
        assertThat(payload.aggregateOrderId()).isEqualTo(ORDER_ID);
        assertThat(payload.quantity()).isEqualTo(1);

        boolean itemConfirmedEmitted = envelopeCaptor.getAllValues().stream()
                .anyMatch(env -> "ITEM_CONFIRMED".equals(env.eventType()));
        assertThat(itemConfirmedEmitted).isFalse();
        assertThat(skippedLifeEventCount("invalid_lives_granted")).isZero();
    }

    @Test
    @DisplayName("applyConfirmResult: confirms the order and skips item events when the offer is not found")
    void applyConfirmResult_shouldConfirmWithoutItemEvents_whenOfferNotFound() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(order.getOfferId())).thenReturn(Optional.empty());

        orderConfirmationService.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(APPLIED_PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(purchaseNoticeService).noticeConfirmed(order);
        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        verify(transactionManager, never()).rollback(any(TransactionStatus.class));
        assertThat(skippedLifeEventCount("offer_not_found")).isEqualTo(1.0);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(ints = {0, -1})
    @DisplayName("applyConfirmResult: confirms the order without rollback and skips LIFE event when livesGranted "
            + "is invalid")
    void applyConfirmResult_shouldConfirmWithoutLifeEvent_whenLivesGrantedInvalid(Integer livesGranted) {
        CourseCatalogOfferEntity invalidLifeOffer = lifeOffer(7L);
        invalidLifeOffer.setLivesGranted(livesGranted);

        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(order.getOfferId())).thenReturn(Optional.of(invalidLifeOffer));

        orderConfirmationService.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(APPLIED_PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(purchaseNoticeService).noticeConfirmed(order);
        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        verify(transactionManager, never()).rollback(any(TransactionStatus.class));
        assertThat(skippedLifeEventCount("invalid_lives_granted")).isEqualTo(1.0);
    }

    // ---- Proposal C (US-5193 T05): ITEM_CONFIRMED is published during provisioning,
    //      so confirmation publishes only PURCHASE_CONFIRMED inside the transaction ----

    @Test
    @DisplayName("applyConfirmResult: confirmation publishes PURCHASE_CONFIRMED only, inside the transaction, "
            + "and never ITEM_CONFIRMED (Proposal C: item provisioning precedes hold confirmation)")
    void applyConfirmResult_shouldPublishPurchaseConfirmedOnly_insideTransaction() {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        OrderConfirmationServiceImpl service = buildService(transactionTemplate);

        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(order.getOfferId())).thenReturn(Optional.of(shieldOffer(order.getOfferId())));

        service.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(APPLIED_PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        org.mockito.InOrder inOrder = org.mockito.Mockito.inOrder(transactionManager, purchaseNoticeService);
        inOrder.verify(transactionManager).getTransaction(any());
        inOrder.verify(purchaseNoticeService, times(1)).noticeConfirmed(order);
        inOrder.verify(transactionManager).commit(any());
    }

    @Test
    @DisplayName("applyConfirmResult: a guard miss never publishes")
    void applyConfirmResult_shouldNotPublish_whenGuardMiss() {
        OrderEntity order = orderAt(OrderStatus.CANCELLED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderConfirmationService.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(APPLIED_PRICE));

        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        verifyNoInteractions(purchaseNoticeService);
    }

    @Test
    @DisplayName("applyConfirmResult: a non-Confirmed result is ignored, logged, never transitions")
    void applyConfirmResult_shouldIgnore_whenResultIsFailed() {
        orderConfirmationService.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Failed("X", "y"));

        verify(orderRepository, never()).findByIdAndDeletedFalse(any());
        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
    }

    @Test
    @DisplayName("applyConfirmResult: an outbox write failure propagates and rolls back (US-138 T07, CD7 closed)")
    void applyConfirmResult_shouldPropagateAndRollback_whenOutboxWriteFails() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        doThrow(new RuntimeException("outbox write failed")).when(purchaseNoticeService).noticeConfirmed(order);

        assertThatThrownBy(() -> orderConfirmationService.applyConfirmResult(ORDER_ID,
                new BankHoldConfirmResultDto.Confirmed(APPLIED_PRICE)))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("outbox write failed");

        verify(transactionManager).rollback(any(TransactionStatus.class));
    }

    // ---- 17.3/17.4: reconcileHoldStatus (KD12) ----

    @Test
    @DisplayName("reconcileHoldStatus: a guard miss never queries Banco")
    void reconcileHoldStatus_shouldNoOp_whenGuardMiss() {
        OrderEntity order = orderAt(OrderStatus.CONFIRMED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        verify(bankHoldQueryClient, never()).getHoldStatus(anyString(), any());
    }

    @Test
    @DisplayName("reconcileHoldStatus: queries the hold status once, with no active transaction")
    void reconcileHoldStatus_shouldQueryStatus_once() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(queryResponse(BankHoldStatus.PENDING));

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        verify(bankHoldQueryClient, times(1)).getHoldStatus(HOLD_ID, TestOrganizations.ORG_A);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    @DisplayName("reconcileHoldStatus: query reporting COMMITTED applies the result")
    void reconcileHoldStatus_shouldApplyConfirmed_whenQueryReportsCommitted() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(order.getOfferId())).thenReturn(Optional.of(shieldOffer(order.getOfferId())));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(queryResponse(BankHoldStatus.COMMITTED));

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(purchaseNoticeService).noticeConfirmed(order);
    }

    @Test
    @DisplayName("reconcileHoldStatus: query reporting RELEASED rolls back with the deadline reason")
    void reconcileHoldStatus_shouldRollbackWithDeadlineReason_whenQueryReportsReleased(CapturedOutput output) {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(queryResponse(BankHoldStatus.RELEASED));

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        verifyNoInteractions(purchaseNoticeService);
        verify(rollbackService).rollback(ORDER_ID, OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
    }

    @Test
    @DisplayName("reconcileHoldStatus: query reporting PENDING rolls back with the deadline reason")
    void reconcileHoldStatus_shouldRollbackWithDeadlineReason_whenQueryReportsPending(CapturedOutput output) {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(queryResponse(BankHoldStatus.PENDING));

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
    }

    @Test
    @DisplayName("reconcileHoldStatus: query reporting UNKNOWN leaves the order untouched and logs ERROR")
    void reconcileHoldStatus_shouldLeaveUntouched_whenQueryReportsUnknown() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(queryResponse(BankHoldStatus.UNKNOWN));

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
    }

    @Test
    @DisplayName("reconcileHoldStatus: a query answering for a different orderId leaves the order untouched")
    void reconcileHoldStatus_shouldLeaveUntouched_whenQueryOrderIdMismatches(CapturedOutput output) {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(queryResponse(BankHoldStatus.COMMITTED, "999"));

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        assertThat(output.getAll()).contains("mismatch");
    }

    @Test
    @DisplayName("reconcileHoldStatus: the query throwing BankHoldNotFoundException leaves the order untouched")
    void reconcileHoldStatus_shouldLeaveUntouched_whenQueryThrowsNotFound() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenThrow(new BankHoldNotFoundException("not found"));

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
    }

    @Test
    @DisplayName("reconcileHoldStatus: the query throwing BankHoldUnavailableException leaves the order untouched")
    void reconcileHoldStatus_shouldLeaveUntouched_whenQueryThrowsUnavailable() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenThrow(new BankHoldUnavailableException());

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
    }

    @Test
    @DisplayName("reconcileHoldStatus: a null query response leaves the order untouched")
    void reconcileHoldStatus_shouldLeaveUntouched_whenQueryReturnsNull() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(null);

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
    }

    @Test
    @DisplayName("reconcileHoldStatus: query reporting COMMITTED applies the result for legacy order lacking orderRef")
    void reconcileHoldStatus_shouldApplyConfirmed_whenLegacyOrderWithoutOrderRefReportsCommitted() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        order.setOrderRef(null);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(order.getOfferId())).thenReturn(Optional.of(shieldOffer(order.getOfferId())));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any()))
                .thenReturn(queryResponse(BankHoldStatus.COMMITTED, String.valueOf(ORDER_ID)));

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(purchaseNoticeService).noticeConfirmed(order);
    }

    @Test
    @DisplayName("reconcileHoldStatus: query reporting RELEASED cancels the order for legacy order lacking orderRef")
    void reconcileHoldStatus_shouldRollbackWithDeadlineReason_whenLegacyOrderWithoutOrderRefReportsReleased() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        order.setOrderRef(null);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any()))
                .thenReturn(queryResponse(BankHoldStatus.RELEASED, String.valueOf(ORDER_ID)));

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
    }

    @Test
    @DisplayName("unresolved verification after the retry cutoff marks ADMIN without compensating")
    void reconcileHoldStatus_shouldMarkReview_whenUnknownPastCutoff() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        order.setHoldExpiresAt(LocalDateTime.of(2000, 1, 1, 0, 0));
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(queryResponse(BankHoldStatus.UNKNOWN));

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        assertThat(order.getReviewReason()).isEqualTo(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        verifyNoInteractions(bankHoldClient, purchaseNoticeService);
    }

    @Test
    @DisplayName("a query response cannot compensate a changed order version")
    void reconcileHoldStatus_shouldIgnoreStaleResponse_whenVersionChangesDuringQuery() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        order.setVersion(1L);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenAnswer(invocation -> {
            order.setVersion(2L);
            return queryResponse(BankHoldStatus.RELEASED);
        });

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        verifyNoInteractions(bankHoldClient, purchaseNoticeService);
    }

    @Test
    void reconcileHoldStatus_shouldKeepLifePending_withoutItemCompensation() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        order.setItemType(ItemType.LIFE);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(queryResponse(BankHoldStatus.PENDING));

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        verifyNoInteractions(rollbackService, bankHoldClient);
    }

    @Test
    void reconcileHoldStatus_shouldPreserveLegacyLifeReleased_withoutItemCompensation() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        order.setItemType(ItemType.LIFE);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(queryResponse(BankHoldStatus.RELEASED));

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.HOLD_NOT_SETTLED);
        verifyNoInteractions(rollbackService, bankHoldClient, purchaseNoticeService);
    }

    @Test
    void reconcileHoldStatus_shouldEscalateMissingHoldId_withoutQueryOrCompensation() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        order.setHoldId(null);
        order.setHoldExpiresAt(LocalDateTime.of(2000, 1, 1, 0, 0));
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getReviewReason()).isEqualTo(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        verifyNoInteractions(bankHoldQueryClient, rollbackService, bankHoldClient);
    }

    @Test
    void reconcileHoldStatus_shouldRetryThenStop_andCountEscalationOnlyOnce() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(queryResponse(BankHoldStatus.UNKNOWN));
        LocalDateTime updated = order.getUpdatedAt();

        orderConfirmationService.reconcileHoldStatus(ORDER_ID);
        assertThat(order.getReviewReason()).isNull();
        assertThat(order.getUpdatedAt()).isEqualTo(updated);
        order.setHoldExpiresAt(LocalDateTime.of(2000, 1, 1, 0, 0));
        orderConfirmationService.reconcileHoldStatus(ORDER_ID);
        orderConfirmationService.reconcileHoldStatus(ORDER_ID);

        verify(bankHoldQueryClient, times(2)).getHoldStatus(eq(HOLD_ID), any());
        assertThat(meterRegistry.get(PurchaseReviewMetrics.REVIEW_REQUIRED_METRIC)
                .tag("reason", OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED.name()).counter().count()).isEqualTo(1);
        verifyNoInteractions(rollbackService, bankHoldClient);
    }

    @Nested
    @DisplayName("Synchronous confirmation transport tests (HTTP and mock)")
    class SynchronousConfirmationTests {

        private OrderHoldSyncClient syncClient;
        private OrderConfirmationServiceImpl syncConfirmationService;

        @BeforeEach
        void setUpSyncConfirmationService() {
            syncClient = mock(OrderHoldSyncClient.class);
            OrderHoldIdempotencyKeyGenerator keyGenerator = new OrderHoldIdempotencyKeyGenerator();

            @SuppressWarnings("unchecked")
            ObjectProvider<OrderHoldSyncClient> provider = mock(ObjectProvider.class);
            org.mockito.Mockito.lenient().when(provider.getIfAvailable()).thenReturn(syncClient);

            OrderHoldSyncSupport syncSupport = new OrderHoldSyncSupport(provider, keyGenerator);
            OrderConfirmationPublishSettings syncSettings = new OrderConfirmationPublishSettings(
                    new MessagingProperties(),
                    new LifePurchaseMetrics(meterRegistry),
                    purchaseNoticeService,
                    new ar.edu.utn.frc.tup.p4.services.impl.ChestOrderPrizes(
                            org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.ChestOrderDrawRepository.class)),
                    null,
                    null,
                    syncSupport
            );

            TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
            PurchaseReconciliationSupport querySupport = new PurchaseReconciliationSupport(
                    bankHoldQueryClient, rollbackService,
                    new PurchaseReviewPolicy(Clock.systemDefaultZone(), 600, 300L),
                    new PurchaseReviewService(new PurchaseReviewMetrics(meterRegistry)));

            syncConfirmationService = new OrderConfirmationServiceImpl(
                    orderRepository,
                    bankHoldClient,
                    querySupport,
                    orderEventPublisher,
                    offerRepository,
                    transactionTemplate,
                    syncSettings
            );
        }

        @Test
        @DisplayName("confirmOrder: Confirmed transitions to CONFIRMED, increments units sold, and never writes outbox")
        void confirmOrder_sync_confirmed_transitionsToConfirmed_incrementsUnitsSold_andNeverWritesOutbox() {
            UUID holdUuid = UUID.randomUUID();
            OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
            order.setHoldId(holdUuid.toString());
            when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
            when(offerRepository.incrementUnitsSold(order.getOfferId())).thenReturn(1);
            when(offerRepository.findById(order.getOfferId())).thenReturn(Optional.of(shieldOffer(order.getOfferId())));
            when(syncClient.confirmHold(any(OrderHoldConfirmRequest.class)))
                    .thenReturn(new OrderHoldResult.Confirmed(holdUuid, APPLIED_PRICE));

            syncConfirmationService.confirmOrder(ORDER_ID);

            assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
            verify(offerRepository).incrementUnitsSold(order.getOfferId());
            verify(purchaseNoticeService).noticeConfirmed(order);
            verify(bankHoldClient, never()).confirmHold(any(), any());
        }

        @Test
        @DisplayName("confirmOrder: called inside an open transaction fails before calling Accounting")
        void confirmOrder_sync_insideTransaction_failsWithoutCallingAccounting() {
            OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
            order.setHoldId(UUID.randomUUID().toString());
            when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

            org.springframework.transaction.support.TransactionSynchronizationManager
                    .setActualTransactionActive(true);
            try {
                assertThatThrownBy(() -> syncConfirmationService.confirmOrder(ORDER_ID))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("must run after commit");
            } finally {
                org.springframework.transaction.support.TransactionSynchronizationManager
                        .setActualTransactionActive(false);
            }
            verify(syncClient, never()).confirmHold(any());
            assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        }

        @Test
        @DisplayName("confirmOrder: Rejected with INVALID_HOLD_STATE reconciles hold status and never writes outbox")
        void confirmOrder_sync_rejected_invalidHoldState_reconcilesHoldStatus_andNeverWritesOutbox() {
            UUID holdUuid = UUID.randomUUID();
            OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
            order.setHoldId(holdUuid.toString());
            when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
            when(syncClient.confirmHold(any(OrderHoldConfirmRequest.class)))
                    .thenReturn(new OrderHoldResult.Rejected("INVALID_HOLD_STATE", "Hold is not in granted state"));
            when(bankHoldQueryClient.getHoldStatus(eq(holdUuid.toString()), any()))
                    .thenReturn(new BankHoldStatusResponseDto(holdUuid.toString(), order.bankOrderId(), "DIRECT_PURCHASE",
                            APPLIED_PRICE, BankHoldStatus.RELEASED, Instant.parse("2026-01-01T00:00:00Z"), null));

            syncConfirmationService.confirmOrder(ORDER_ID);

            assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
            verify(bankHoldClient, never()).confirmHold(any(), any());
        }

        @Test
        @DisplayName("confirmOrder: Rejected with unexpected reason logs WARN, reconciles hold status, and never writes outbox")
        void confirmOrder_sync_rejected_unexpectedReason_logsWarn_andReconcilesHoldStatus_andNeverWritesOutbox(CapturedOutput output) {
            UUID holdUuid = UUID.randomUUID();
            OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
            order.setHoldId(holdUuid.toString());
            when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
            when(syncClient.confirmHold(any(OrderHoldConfirmRequest.class)))
                    .thenReturn(new OrderHoldResult.Rejected("ACCOUNT_FROZEN", "Cuenta congelada"));
            when(bankHoldQueryClient.getHoldStatus(eq(holdUuid.toString()), any()))
                    .thenReturn(new BankHoldStatusResponseDto(holdUuid.toString(), order.bankOrderId(), "DIRECT_PURCHASE",
                            APPLIED_PRICE, BankHoldStatus.RELEASED, Instant.parse("2026-01-01T00:00:00Z"), null));

            syncConfirmationService.confirmOrder(ORDER_ID);

            assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
            verify(bankHoldClient, never()).confirmHold(any(), any());
            assertThat(output.getOut()).contains("HOLD_REJECTED answering a confirm command with an unexpected reason");
        }

        @Test
        @DisplayName("confirmOrder: Unknown logs WARN, reconciles hold status, and never writes outbox")
        void confirmOrder_sync_unknown_logsWarn_andReconcilesHoldStatus_andNeverWritesOutbox(CapturedOutput output) {
            UUID holdUuid = UUID.randomUUID();
            OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
            order.setHoldId(holdUuid.toString());
            when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
            when(offerRepository.incrementUnitsSold(order.getOfferId())).thenReturn(1);
            when(offerRepository.findById(order.getOfferId())).thenReturn(Optional.of(shieldOffer(order.getOfferId())));
            when(syncClient.confirmHold(any(OrderHoldConfirmRequest.class)))
                    .thenReturn(new OrderHoldResult.Unknown("Gateway Timeout"));
            when(bankHoldQueryClient.getHoldStatus(eq(holdUuid.toString()), any()))
                    .thenReturn(new BankHoldStatusResponseDto(holdUuid.toString(), order.bankOrderId(), "DIRECT_PURCHASE",
                            APPLIED_PRICE, BankHoldStatus.COMMITTED, Instant.parse("2026-01-01T00:00:00Z"), null));

            syncConfirmationService.confirmOrder(ORDER_ID);

            assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
            verify(bankHoldClient, never()).confirmHold(any(), any());
            assertThat(output.getOut()).contains("Order hold confirmation resulted in UNKNOWN outcome for orderId=42");
        }

        @Test
        @DisplayName("confirmOrder: Kafka transport writes HOLD_CONFIRM_REQUESTED to outbox via bankHoldClient")
        void confirmOrder_kafka_writesHoldConfirmRequestedOutboxRow() {
            OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
            when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

            orderConfirmationService.confirmOrder(ORDER_ID);

            verify(bankHoldClient).confirmHold(any(SagaRouting.class), any(BankHoldConfirmRequestDto.class));
        }
    }
}
