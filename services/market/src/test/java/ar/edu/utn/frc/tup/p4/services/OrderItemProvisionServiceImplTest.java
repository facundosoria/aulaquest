package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.services.impl.ChestOrderPrizes;
import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.services.impl.ConfirmationDeadlineGuard;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseMembershipCheckTrigger;
import ar.edu.utn.frc.tup.p4.services.impl.ConfirmationDeadlinePolicy;
import ar.edu.utn.frc.tup.p4.services.impl.ItemConfirmedIconPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.ItemProvisionDispatcher;
import ar.edu.utn.frc.tup.p4.services.impl.OrderClosureEffects;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.CreditRetryKind;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.OrderConfirmationService;
import ar.edu.utn.frc.tup.p4.services.impl.OrderItemProvisionServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseMembershipCheckServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link OrderItemProvisionServiceImpl} (Phase 5, HD4-HD7;
 * US-138 T07 Phase 10, D1: {@code requestProvision} repinned to a
 * fire-and-forget outbox command; Phase 18, KD13: {@code failProvision}
 * collapses to one transaction, the release is now a fire-and-forget outbox
 * command carrying a fixed {@code releaseReason}, and the best-effort
 * release-failure reconciliation is removed entirely). Same FD4-style
 * pattern as {@code OrderHoldServiceImplTest}: a real
 * {@link TransactionTemplate} over a mocked {@link PlatformTransactionManager}.
 */
@ExtendWith({MockitoExtension.class, org.springframework.boot.test.system.OutputCaptureExtension.class})
class OrderItemProvisionServiceImplTest {

    private static final Long ORDER_ID = 42L;
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";
    private static final String HOLD_ID = "hld-77";
    private static final Long OFFER_ID = 7L;
    private static final BankHoldReleaseReason RELEASE_REASON_PURCHASE_NOT_COMPLETED =
            BankHoldReleaseReason.PURCHASE_NOT_COMPLETED;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private ar.edu.utn.frc.tup.p4.repositories.ChestOrderDrawRepository chestOrderDrawRepository;

    @Mock
    private OrderEventPublisher orderEventPublisher;

    @Mock
    private BankHoldClient bankHoldClient;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private OfferStockService offerStockService;

    @Mock
    private PurchaseNoticeService purchaseNoticeService;

    @Mock
    private OrderConfirmationService orderConfirmationService;

    @Mock
    private PurchaseRollbackService purchaseRollbackService;

    @Mock
    private MembershipRevalidationService membershipRevalidationService;

    @Mock
    private PurchaseMembershipCheckTrigger membershipCheckTrigger;

    @Mock
    private CreditRetryService creditRetryService;

    private Clock clock;

    private ConfirmationDeadlineGuard confirmationDeadlineGuard;

    private MessagingProperties messagingProperties;

    private OrderClosureEffects orderClosureEffects;

    private OrderItemProvisionServiceImpl orderItemProvisionService;

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));

        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        messagingProperties = new MessagingProperties();
        orderClosureEffects = new OrderClosureEffects(offerStockService, purchaseNoticeService);
        clock = Clock.fixed(Instant.now(), ZoneId.systemDefault());
        confirmationDeadlineGuard = new ConfirmationDeadlineGuard(orderConfirmationService,
                new ConfirmationDeadlinePolicy(clock, 90, 0.3, 300L), purchaseRollbackService,
                membershipRevalidationService, membershipCheckTrigger);
        ItemProvisionDispatcher itemProvisionDispatcher = new ItemProvisionDispatcher(
                orderEventPublisher, messagingProperties, new ItemConfirmedIconPolicy(false));
        orderItemProvisionService = new OrderItemProvisionServiceImpl(orderRepository, offerRepository,
                itemProvisionDispatcher, bankHoldClient, transactionTemplate,
                orderClosureEffects, confirmationDeadlineGuard, new ChestOrderPrizes(chestOrderDrawRepository),
                creditRetryService);
    }

    private OrderEntity orderAt(OrderStatus status) {
        return orderAt(status, null);
    }

    private OrderEntity orderAt(OrderStatus status, String stockReservationId) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(OFFER_ID)
                .appliedPrice(new BigDecimal("350.00"))
                .status(status)
                .holdId(HOLD_ID)
                .stockReservationId(stockReservationId)
                .idempotencyKey("idemp-1234")
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
    }

    private CourseCatalogOfferEntity shieldOffer() {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(OFFER_ID)
                .courseId(COURSE_ID)
                .templateId("tmpl-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(350)
                .charges(3)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .active(true)
                .deleted(false)
                .build();
    }

    // ---- US-7697 T01: requestProvision transitions HOLD_GRANTED -> ITEM_PROVISION_REQUESTED and
    //      writes ITEM_CONFIRMED to the outbox inside TX-A; no result is applied synchronously ----

    @Test
    @DisplayName("requestProvision: TX-A transitions HOLD_GRANTED -> ITEM_PROVISION_REQUESTED and publishes "
            + "ITEM_CONFIRMED to market.events with the canonical UUID orderId, applying no result synchronously")
    void requestProvision_shouldTransitionToItemProvisionRequested_andPublishItemConfirmed() {
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = orderAt(OrderStatus.HOLD_GRANTED);
        order.setOrderRef(orderRef);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(OFFER_ID)).thenReturn(Optional.of(shieldOffer()));

        orderItemProvisionService.requestProvision(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISION_REQUESTED);
        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), any(), envelopeCaptor.capture());

        EventEnvelope<?> envelope = envelopeCaptor.getValue();
        assertThat(envelope.eventType()).isEqualTo("ITEM_CONFIRMED");
        assertThat(envelope.producer()).isEqualTo("market-service");
        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) envelope.payload();
        assertThat(payload.studentId()).isEqualTo(STUDENT_ID);
        assertThat(payload.courseId()).isEqualTo(COURSE_ID);
        assertThat(payload.orderId()).isEqualTo(orderRef.toString());
        assertThat(payload.catalogItemId()).isEqualTo(String.valueOf(OFFER_ID));
        assertThat(payload.itemName()).isEqualTo("Escudo");
        assertThat(payload.itemType()).isEqualTo(ItemType.SHIELD);
        assertThat(payload.effect()).isEqualTo("ABSORB_FAILURE");
        assertThat(payload.maxCharges()).isEqualTo(3);
        assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.PRACTICAL_ONLY);
        assertThat(payload.aggregateOrderId()).isEqualTo(ORDER_ID);
        verify(orderConfirmationService, never()).confirmOrder(any());
    }

    @Test
    @DisplayName("requestProvision: ITEM_CONFIRMED is written inside TX-A, strictly before it commits")
    void requestProvision_shouldPublishItemConfirmed_beforeTxACommits() {
        OrderEntity order = orderAt(OrderStatus.HOLD_GRANTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(OFFER_ID)).thenReturn(Optional.of(shieldOffer()));

        orderItemProvisionService.requestProvision(ORDER_ID);

        org.mockito.InOrder inOrder = org.mockito.Mockito.inOrder(transactionManager, orderEventPublisher);
        inOrder.verify(transactionManager).getTransaction(any());
        inOrder.verify(orderEventPublisher).publishForOrder(any(), any(), any());
        inOrder.verify(transactionManager).commit(any());
    }

    @Test
    @DisplayName("requestProvision: a TTL boost sends its duration in ITEM_CONFIRMED and no maxCharges")
    void requestProvision_shouldSendDurationMinutes_forTtlBoost() {
        OrderEntity order = orderAt(OrderStatus.HOLD_GRANTED);
        CourseCatalogOfferEntity boostOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(OFFER_ID)
                .courseId(COURSE_ID)
                .templateId("tmpl-boost-xp")
                .itemType(ItemType.BOOST_XP)
                .customName("Elixir de XP")
                .coinPrice(400)
                .multiplier(new BigDecimal("1.50"))
                .boostMode(BoostMode.TTL)
                .durationMinutes(120)
                .active(true)
                .deleted(false)
                .build();
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(OFFER_ID)).thenReturn(Optional.of(boostOffer));

        orderItemProvisionService.requestProvision(ORDER_ID);

        ArgumentCaptor<EventEnvelope<?>> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), any(), envelopeCaptor.capture());
        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) envelopeCaptor.getValue().payload();
        assertThat(payload.durationMinutes()).isEqualTo(120);
        assertThat(payload.maxCharges()).isNull();
    }

    // ---- US-7697 T01: a LIFE order publishes no ITEM_CONFIRMED and confirms the hold directly ----

    @Test
    @DisplayName("requestProvision: a LIFE order skips ITEM_CONFIRMED, reaches ITEM_PROVISIONED and confirms the hold")
    void requestProvision_shouldConfirmDirectly_whenOfferIsLife() {
        OrderEntity order = orderAt(OrderStatus.HOLD_GRANTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        CourseCatalogOfferEntity lifeOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(OFFER_ID)
                .courseId(COURSE_ID)
                .templateId("tmpl-life")
                .itemType(ItemType.LIFE)
                .customName("Vida extra")
                .coinPrice(100)
                .livesGranted(1)
                .active(true)
                .deleted(false)
                .build();
        when(offerRepository.findById(OFFER_ID)).thenReturn(Optional.of(lifeOffer));

        orderItemProvisionService.requestProvision(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
        verify(orderConfirmationService).confirmOrder(ORDER_ID);
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("requestProvision: a ROBOT_SKIN order is never sent to Accounting, reaches ITEM_PROVISIONED and confirms directly")
    void requestProvision_shouldConfirmDirectly_whenOfferIsRobotSkin() {
        OrderEntity order = orderAt(OrderStatus.HOLD_GRANTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        CourseCatalogOfferEntity skinOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(OFFER_ID)
                .courseId(COURSE_ID)
                .templateId("tpl-skin-robot-red")
                .itemType(ItemType.ROBOT_SKIN)
                .customName("Skin de robot: Rojo")
                .coinPrice(150)
                .active(true)
                .deleted(false)
                .build();
        when(offerRepository.findById(OFFER_ID)).thenReturn(Optional.of(skinOffer));

        orderItemProvisionService.requestProvision(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        // The dispatcher is the only writer of ITEM_CONFIRMED: no publish means no Accounting item.
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
        verify(orderConfirmationService).confirmOrder(ORDER_ID);
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("requestProvision: a LIFE confirmOrder failure rolls back TX-A, so ITEM_PROVISIONED is never committed")
    void requestProvision_shouldRollBackTxA_whenLifeConfirmFails() {
        OrderEntity order = orderAt(OrderStatus.HOLD_GRANTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        CourseCatalogOfferEntity lifeOffer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(OFFER_ID)
                .courseId(COURSE_ID)
                .templateId("tmpl-life")
                .itemType(ItemType.LIFE)
                .customName("Vida extra")
                .coinPrice(100)
                .livesGranted(1)
                .build();
        when(offerRepository.findById(OFFER_ID)).thenReturn(Optional.of(lifeOffer));
        doThrow(new IllegalStateException("outbox down"))
                .when(orderConfirmationService).confirmOrder(ORDER_ID);

        assertThatThrownBy(() -> orderItemProvisionService.requestProvision(ORDER_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("outbox down");

        verify(transactionManager).rollback(any(TransactionStatus.class));
        verify(transactionManager, never()).commit(any(TransactionStatus.class));
    }

    // ---- 5.4: requestProvision guard miss -> no publish, no mutation ----

    @Test
    @DisplayName("requestProvision: an order not currently HOLD_GRANTED is ignored, no publish, no mutation")
    void requestProvision_shouldIgnoreOrder_whenNotHoldGranted() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.requestProvision(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
        verify(offerRepository, never()).findById(any());
    }

    @Test
    @DisplayName("requestProvision: a missing order is ignored, no publish, no mutation")
    void requestProvision_shouldIgnoreMissingOrder() {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.empty());

        orderItemProvisionService.requestProvision(ORDER_ID);

        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
    }

    // ---- 5.5: requestProvision with a missing offer compensates with OFFER_NOT_FOUND ----

    @Test
    @DisplayName("requestProvision: a missing offer skips ITEM_CONFIRMED and compensates by releasing the hold "
            + "with the fixed PURCHASE_NOT_COMPLETED reason")
    void requestProvision_shouldCompensate_whenOfferMissing() {
        OrderEntity order = orderAt(OrderStatus.HOLD_GRANTED, "stk-rsv-abc");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(OFFER_ID)).thenReturn(Optional.empty());

        orderItemProvisionService.requestProvision(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.ITEM_PROVISION_FAILED);
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
        verifyReleaseCommand(HOLD_ID);
        verify(offerStockService).release(OFFER_ID);
        verify(purchaseNoticeService).noticeFailed(order);
    }

    // ---- 5.7: ITEM_CREDITED -> ITEM_PROVISIONED, no releaseHold, no stock release, then confirms ----

    @Test
    @DisplayName("applyItemCredited: pasa a ITEM_PROVISIONED con marca pending y solicita revalidación after-commit")
    void applyItemCredited_shouldTransitionToItemProvisioned_whenItemCredited() {
        // Given: orden en ITEM_PROVISION_REQUESTED
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISION_REQUESTED, "stk-rsv-abc");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        // When: se procesa ITEM_CREDITED
        orderItemProvisionService.applyItemCredited(ORDER_ID);

        // Then: avanza a ITEM_PROVISIONED con pending y solicita trigger after-commit sin confirmar ni liberar
        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        assertThat(order.isMembershipCheckPending()).isTrue();
        verify(membershipCheckTrigger).requestAfterCommit(ORDER_ID);
        verify(bankHoldClient, never()).releaseHold(any(), any());
        verify(offerStockService, never()).release(any());
        verify(purchaseNoticeService, never()).noticeFailed(any());
        verifyNoInteractions(orderConfirmationService);
    }

    // ---- 5.7a (D4): a guard miss never triggers order confirmation ----

    @Test
    @DisplayName("applyItemCredited: a guard miss (order already left ITEM_PROVISION_REQUESTED) never triggers confirmation")
    void applyItemCredited_shouldNotTriggerConfirmation_whenGuardMiss() {
        OrderEntity order = orderAt(OrderStatus.CANCELLED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.applyItemCredited(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(orderConfirmationService, never()).confirmOrder(any());
    }

    // ---- US-7697 T03: a credit past the confirmation deadline rolls back instead of confirming ----

    private OrderEntity requestedOrderExpiringIn(long seconds) {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISION_REQUESTED, "stk-rsv-abc");
        long elapsed = 300L - seconds;
        LocalDateTime grantTime = LocalDateTime.ofInstant(clock.instant().minusSeconds(elapsed), clock.getZone());
        order.setCreatedAt(grantTime);
        order.setUpdatedAt(grantTime);
        order.setHoldExpiresAt(LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).plusSeconds(seconds));
        return order;
    }

    @Test
    @DisplayName("applyItemCredited: a credit past the confirmation deadline rolls back instead of confirming")
    void applyItemCredited_shouldRollBack_whenCreditArrivesPastTheDeadline() {
        OrderEntity order = requestedOrderExpiringIn(30);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.applyItemCredited(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        assertThat(order.isMembershipCheckPending()).isFalse();
        verify(purchaseRollbackService).rollback(ORDER_ID, OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        verify(orderConfirmationService, never()).confirmOrder(any());
        verifyNoInteractions(membershipCheckTrigger);
        org.mockito.InOrder inOrder = org.mockito.Mockito.inOrder(transactionManager, purchaseRollbackService);
        inOrder.verify(transactionManager).getTransaction(any());
        inOrder.verify(purchaseRollbackService).rollback(ORDER_ID,
                OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        inOrder.verify(transactionManager).commit(any());
    }

    @Test
    @DisplayName("applyItemCredited: un crédito antes del deadline marca pending y solicita trigger after-commit")
    void applyItemCredited_shouldScheduleMembershipCheck_whenCreditArrivesBeforeTheDeadline() {
        // Given: orden en término
        OrderEntity order = requestedOrderExpiringIn(200);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        // When: se procesa ITEM_CREDITED
        orderItemProvisionService.applyItemCredited(ORDER_ID);

        // Then: marca pending y registra trigger after-commit en la misma transacción
        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        assertThat(order.isMembershipCheckPending()).isTrue();
        verify(membershipCheckTrigger).requestAfterCommit(ORDER_ID);
        verifyNoInteractions(orderConfirmationService);
        verify(purchaseRollbackService, never()).rollback(any(), any());
        org.mockito.InOrder inOrder = org.mockito.Mockito.inOrder(transactionManager, membershipCheckTrigger);
        inOrder.verify(transactionManager).getTransaction(any());
        inOrder.verify(membershipCheckTrigger).requestAfterCommit(ORDER_ID);
        inOrder.verify(transactionManager).commit(any());
    }

    @Test
    @DisplayName("applyItemCredited: orden legacy fija holdExpiresAt antes de la transición y el worker a los 120s hace rollback por deadline")
    void applyItemCredited_legacyOrderPinsExpiryBeforeTransition_andWorkerRollsBackAfter120s() {
        // Given: reloj fijado en America/Argentina/Cordoba, margen 90s, TTL de OrderHoldService
        ZoneId zone = ZoneId.of("America/Argentina/Cordoba");
        Instant creditInstant = Instant.parse("2026-10-05T15:00:00Z");
        Clock creditClock = Clock.fixed(creditInstant, zone);
        ConfirmationDeadlinePolicy creditPolicy = new ConfirmationDeadlinePolicy(creditClock, 90L, 0.3, 300L);
        ConfirmationDeadlineGuard localGuard = new ConfirmationDeadlineGuard(
                orderConfirmationService, creditPolicy, purchaseRollbackService,
                membershipRevalidationService, membershipCheckTrigger);

        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        ItemProvisionDispatcher itemProvisionDispatcher = new ItemProvisionDispatcher(
                orderEventPublisher, messagingProperties, new ItemConfirmedIconPolicy(false));
        OrderItemProvisionServiceImpl localProvisionService = new OrderItemProvisionServiceImpl(
                orderRepository, offerRepository, itemProvisionDispatcher, bankHoldClient,
                transactionTemplate, orderClosureEffects, localGuard,
                new ChestOrderPrizes(chestOrderDrawRepository), creditRetryService);

        // Orden legacy: holdExpiresAt == null, ITEM_PROVISION_REQUESTED, updatedAt = now - 209s
        LocalDateTime creditLocalTime = LocalDateTime.ofInstant(creditInstant, zone);
        LocalDateTime legacyUpdatedAt = creditLocalTime.minusSeconds(209L);
        OrderEntity order = OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(OFFER_ID)
                .status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .holdId(HOLD_ID)
                .updatedAt(legacyUpdatedAt)
                .holdExpiresAt(null)
                .deleted(false)
                .build();
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        // When: se ejecuta applyItemCredited por el camino REAL de producción
        localProvisionService.applyItemCredited(ORDER_ID);

        // Then: la orden avanzó a ITEM_PROVISIONED, pendiente marcada
        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        assertThat(order.isMembershipCheckPending()).isTrue();

        // holdExpiresAt debe ser EXACTAMENTE el (original updatedAt + TTL) convertido a UTC,
        // y NO estar basado en el updatedAt refrescado por applyTransition
        Instant expectedExpiryInstant = legacyUpdatedAt.atZone(zone).toInstant()
                .plusSeconds(OrderHoldService.HOLD_TTL_SECONDS);
        LocalDateTime expectedExpiryUtc = LocalDateTime.ofInstant(expectedExpiryInstant, ZoneOffset.UTC);
        assertThat(order.getHoldExpiresAt()).isEqualTo(expectedExpiryUtc);

        // El updatedAt fue refrescado por applyTransition a LocalDateTime.now(),
        // verificamos que holdExpiresAt NO coincide con el valor que resultaría de updatedAt refrescado
        Instant refreshedExpiryInstant = order.getUpdatedAt().atZone(zone).toInstant()
                .plusSeconds(OrderHoldService.HOLD_TTL_SECONDS);
        LocalDateTime refreshedExpiryUtc = LocalDateTime.ofInstant(refreshedExpiryInstant, ZoneOffset.UTC);
        assertThat(order.getHoldExpiresAt()).isNotEqualTo(refreshedExpiryUtc);

        // Worker corriendo 120s después: el hold original expiró en +91s, por lo que a +120s ya está vencido
        Instant workerInstant = creditInstant.plusSeconds(120L);
        Clock workerClock = Clock.fixed(workerInstant, zone);
        ConfirmationDeadlinePolicy workerPolicy = new ConfirmationDeadlinePolicy(workerClock, 90L, 0.3, 300L);
        when(orderRepository.claimMembershipCheck(ORDER_ID)).thenReturn(1);

        PurchaseMembershipCheckServiceImpl workerService = new PurchaseMembershipCheckServiceImpl(
                orderRepository, workerPolicy, membershipRevalidationService,
                orderConfirmationService, purchaseRollbackService, transactionTemplate, 10);

        workerService.checkAndConfirm(ORDER_ID);

        // El worker decide ROLLBACK con CONFIRMATION_DEADLINE_EXCEEDED y NUNCA llama a Cursos ni a confirmOrder
        verify(purchaseRollbackService).rollback(ORDER_ID, OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        verifyNoInteractions(membershipRevalidationService);
        verifyNoInteractions(orderConfirmationService);
    }

    // ---- 18.1/18.2 (KD13): failProvision is a single transaction; release always carries the fixed reason ----

    @Test
    @DisplayName("failProvision: collapses to one transaction — cancel, release stock, and write the release "
            + "outbox command with releaseReason=PURCHASE_NOT_COMPLETED, all inside it")
    void failProvision_shouldCollapseToOneTransaction() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISION_REQUESTED, "stk-rsv-abc");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.failProvision(ORDER_ID, "ITEM_PROVISION_FAILED");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.ITEM_PROVISION_FAILED);
        verify(transactionManager, org.mockito.Mockito.times(1)).getTransaction(any());
        verify(transactionManager, org.mockito.Mockito.times(1)).commit(any());
        verifyReleaseCommand(HOLD_ID);
        verify(offerStockService).release(OFFER_ID);
    }

    // ---- 5.11: a null holdId skips releaseHold entirely and still finalizes ----

    @Test
    @DisplayName("failProvision: a null holdId skips releaseHold and still transitions to CANCELLED")
    void failProvision_shouldSkipRelease_whenHoldIdIsNull() {
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(OFFER_ID)
                .appliedPrice(new BigDecimal("350.00"))
                .status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .holdId(null)
                .idempotencyKey("idemp-1234")
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.failProvision(ORDER_ID, "OFFER_NOT_FOUND");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    // ---- 5.12: late/duplicate results after leaving ITEM_PROVISION_REQUESTED are no-ops ----

    @Test
    @DisplayName("applyItemCredited: a late ITEM_CREDITED after CANCELLED is ignored, no throw, no second transition")
    void applyItemCredited_shouldIgnoreLateResult_whenOrderAlreadyCancelled() {
        OrderEntity order = orderAt(OrderStatus.CANCELLED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.applyItemCredited(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("applyItemCredited: a duplicate ITEM_CREDITED after ITEM_PROVISIONED is ignored, no throw, no second transition")
    void applyItemCredited_shouldIgnoreDuplicateResult_whenOrderAlreadyProvisioned() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.applyItemCredited(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        verify(bankHoldClient, never()).releaseHold(any(), any());
        verify(orderConfirmationService, never()).confirmOrder(any());
    }

    @Test
    @DisplayName("applyItemCredited: a late ITEM_CREDITED after CONFIRMED is ignored, no throw, no second transition")
    void applyItemCredited_shouldIgnoreLateResult_whenOrderAlreadyConfirmed() {
        OrderEntity order = orderAt(OrderStatus.CONFIRMED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.applyItemCredited(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(bankHoldClient, never()).releaseHold(any(), any());
        verify(orderConfirmationService, never()).confirmOrder(any());
        verify(purchaseRollbackService, never()).rollback(any(), any());
    }

    @Test
    @DisplayName("applyItemCredited: a late ITEM_CREDITED after REJECTED is ignored, no throw, no second transition")
    void applyItemCredited_shouldIgnoreLateResult_whenOrderAlreadyRejected() {
        OrderEntity order = orderAt(OrderStatus.REJECTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.applyItemCredited(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.REJECTED);
        verify(bankHoldClient, never()).releaseHold(any(), any());
        verify(orderConfirmationService, never()).confirmOrder(any());
        verify(purchaseRollbackService, never()).rollback(any(), any());
    }

    @Test
    @DisplayName("requestProvision: a guard miss during compensation never releases the hold twice")
    void guard_shouldNotReleaseHold_whenOperationIsDiscarded() {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.empty());

        orderItemProvisionService.requestProvision(ORDER_ID);
        orderItemProvisionService.failProvision(ORDER_ID, "ITEM_PROVISION_FAILED");

        verify(bankHoldClient, never()).releaseHold(any(), any());
        verify(offerStockService, never()).release(any());
    }

    // ---- 5.13: stock is released only when stockReservationId != null ----

    @Test
    @DisplayName("failProvision: an unlimited-stock order (no stockReservationId) never calls release")
    void failProvision_shouldNotReleaseStock_whenNoReservation() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISION_REQUESTED, null);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.failProvision(ORDER_ID, "ITEM_PROVISION_FAILED");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(offerStockService, never()).release(any());
    }

    @Test
    @DisplayName("failProvision: a finite-stock order (stockReservationId set) releases the reserved unit once")
    void failProvision_shouldReleaseStock_whenReservationExists() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISION_REQUESTED, "stk-rsv-xyz");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.failProvision(ORDER_ID, "ITEM_PROVISION_FAILED");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(offerStockService, org.mockito.Mockito.times(1)).release(OFFER_ID);
    }

    @Test
    @DisplayName("applyItemCreditFailed: cancels with ITEM_CREDIT_FAILED, releases stock and hold, with zero revoke")
    void applyItemCreditFailed_shouldCancelAndRelease_whenGuarded() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISION_REQUESTED, "stk-rsv-xyz");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.applyItemCreditFailed(ORDER_ID, "INVENTORY_CAPACITY_EXCEEDED");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.ITEM_CREDIT_FAILED);
        verify(offerStockService).release(OFFER_ID);
        verify(purchaseNoticeService).noticeFailed(order);
        verifyReleaseCommand(HOLD_ID);
    }

    @Test
    @DisplayName("applyItemCreditFailed: no-ops when order is not at ITEM_PROVISION_REQUESTED")
    void applyItemCreditFailed_shouldNoOp_whenStatusMismatch() {
        OrderEntity order = orderAt(OrderStatus.CONFIRMED, null);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.applyItemCreditFailed(ORDER_ID, "INVENTORY_CAPACITY_EXCEEDED");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(bankHoldClient, never()).releaseHold(any(), any());
        verify(offerStockService, never()).release(any());
        verify(purchaseNoticeService, never()).noticeFailed(any());
    }

    @Test
    @DisplayName("applyItemCreditFailed: TECHNICAL_FAILURE with resends left keeps the order, hold and stock "
            + "(tpi-market#427)")
    void applyItemCreditFailed_shouldScheduleResend_onTechnicalFailure() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISION_REQUESTED, "stk-rsv-xyz");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(creditRetryService.scheduleResend(order, CreditRetryKind.ITEM)).thenReturn(true);

        orderItemProvisionService.applyItemCreditFailed(ORDER_ID, "TECHNICAL_FAILURE");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISION_REQUESTED);
        assertThat(order.getCancellationReason()).isNull();
        verify(bankHoldClient, never()).releaseHold(any(), any());
        verify(offerStockService, never()).release(any());
        verify(purchaseNoticeService, never()).noticeFailed(any());
    }

    @Test
    @DisplayName("applyItemCreditFailed: TECHNICAL_FAILURE with no resends left cancels and releases as before "
            + "(tpi-market#427)")
    void applyItemCreditFailed_shouldCancel_whenResendsExhausted() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISION_REQUESTED, "stk-rsv-xyz");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(creditRetryService.scheduleResend(order, CreditRetryKind.ITEM)).thenReturn(false);

        orderItemProvisionService.applyItemCreditFailed(ORDER_ID, "TECHNICAL_FAILURE");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.ITEM_CREDIT_FAILED);
        verify(offerStockService).release(OFFER_ID);
        verify(purchaseNoticeService).noticeFailed(order);
        verifyReleaseCommand(HOLD_ID);
    }

    @Test
    @DisplayName("applyItemCreditFailed: TECHNICAL_FAILURE for an order no longer waiting schedules nothing")
    void applyItemCreditFailed_shouldNoOp_onTechnicalFailureForSettledOrder() {
        OrderEntity order = orderAt(OrderStatus.CONFIRMED, null);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.applyItemCreditFailed(ORDER_ID, "TECHNICAL_FAILURE");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(creditRetryService, never()).scheduleResend(any(), any());
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("applyItemCreditFailed: a final reason never schedules a resend")
    void applyItemCreditFailed_shouldNotResend_onFinalReason() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISION_REQUESTED, "stk-rsv-xyz");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderItemProvisionService.applyItemCreditFailed(ORDER_ID, "ACCOUNT_INACTIVE");

        verify(creditRetryService, never()).scheduleResend(any(), any());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    /**
     * Verifies a release outbox command was written for {@code holdId} with
     * the fixed {@code PURCHASE_NOT_COMPLETED} reason and a {@code null}
     * caller-supplied {@code correlationId} (KD13, D1).
     *
     * @param holdId expected {@code holdId} on the release command
     */
    private void verifyReleaseCommand(String holdId) {
        ArgumentCaptor<BankHoldReleaseRequestDto> requestCaptor =
                ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        verify(bankHoldClient).releaseHold(any(SagaRouting.class), requestCaptor.capture());
        assertThat(requestCaptor.getValue().holdId()).isEqualTo(holdId);
        assertThat(requestCaptor.getValue().correlationId()).isNull();
        assertThat(requestCaptor.getValue().releaseReason()).isEqualTo(RELEASE_REASON_PURCHASE_NOT_COMPLETED);
    }
}
