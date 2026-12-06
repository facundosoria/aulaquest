package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.dtos.events.ChestRewardCreditPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.ChestXpCreditPayloadDto;
import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.configs.OrderConfirmationPublishSettings;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.LifePurchaseConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChestOrderDrawRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.ChestOrderPrizes;
import ar.edu.utn.frc.tup.p4.services.impl.LifePurchaseMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.OrderConfirmationServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReconciliationSupport;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Confirmation of a chest order (US-12004 T04 / Task #12019): no offer's units sold change, and a
 * life prize publishes {@code LIFE_PURCHASE_CONFIRMED} with the lives of the stored copy, only
 * after {@code HOLD_CONFIRMED} (CA5), on the normal path and on the hold reconciliation.
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class OrderConfirmationChestTest {

    private static final Long ORDER_ID = 42L;
    private static final UUID ORDER_REF = UUID.fromString("c73e1c66-419b-4b21-b0db-6e65b7f1165d");
    private static final String HOLD_ID = "hld-77";
    private static final BigDecimal PRICE = new BigDecimal("150.00");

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
    private ChestOrderDrawRepository drawRepository;

    @Mock
    private PurchaseNoticeService purchaseNoticeService;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private PurchaseRollbackService rollbackService;

    private SimpleMeterRegistry meterRegistry;

    private OrderConfirmationServiceImpl service;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        service = new OrderConfirmationServiceImpl(orderRepository, bankHoldClient,
                new PurchaseReconciliationSupport(bankHoldQueryClient, rollbackService,
                        new PurchaseReviewPolicy(Clock.systemDefaultZone(), 600, 300L),
                        new PurchaseReviewService(new PurchaseReviewMetrics(meterRegistry))),
                orderEventPublisher, offerRepository, new TransactionTemplate(transactionManager),
                new OrderConfirmationPublishSettings(new MessagingProperties(), new LifePurchaseMetrics(meterRegistry),
                        purchaseNoticeService, new ChestOrderPrizes(drawRepository)));
    }

    private static final String XP_COURSE = "8a1f3c52-6d4e-4b7a-9c0d-2e5f7a9b1c3d";
    private static final String XP_STUDENT = "3b9e7d21-0c6a-4f58-8e2b-5d1a9c7f4e60";

    private OrderEntity chestOrder(ItemType itemType, int quantity) {
        return chestOrder(itemType, quantity, "COURSE_PROG4_2026", "student-1");
    }

    private OrderEntity xpChestOrder() {
        return chestOrder(null, 1, XP_COURSE, XP_STUDENT);
    }

    private OrderEntity chestOrder(ItemType itemType, int quantity, String courseId, String studentId) {
        OrderEntity order = OrderEntity.builder().id(ORDER_ID).organizationId(ORG_A).orderRef(ORDER_REF).courseId(courseId)
                .studentId(studentId).orderKind(OrderKind.CHEST).chestId(7L).offerName("Cofre")
                .itemType(itemType).quantity(quantity).appliedPrice(PRICE).status(OrderStatus.ITEM_PROVISIONED)
                .holdId(HOLD_ID).holdExpiresAt(java.time.LocalDateTime.now().plusMinutes(10))
                .idempotencyKey("k").deleted(false).build();
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        return order;
    }

    private void givenDraw(AuctionItemSnapshot copy) {
        when(drawRepository.findByOrganizationIdAndOrderId(ORG_A, ORDER_ID)).thenReturn(Optional.of(ChestOrderDrawEntity.builder().id(9L)
                .orderId(ORDER_ID).chestId(7L).rewardId(31L).chestName("Cofre").rewardName(copy.getItemName())
                .rarity(ChestRarity.RARE).itemSnapshot(copy).build()));
    }

    private void givenCoinsDraw(Integer amount) {
        when(drawRepository.findByOrganizationIdAndOrderId(ORG_A, ORDER_ID)).thenReturn(Optional.of(ChestOrderDrawEntity.builder().id(9L)
                .orderId(ORDER_ID).chestId(7L).rewardId(31L).chestName("Cofre").rewardName("150 monedas")
                .rarity(ChestRarity.EPIC).rewardKind(ChestRewardKind.COINS).coinAmount(amount).itemValue(amount)
                .build()));
    }

    private void givenXpDraw(Integer amount) {
        when(drawRepository.findByOrganizationIdAndOrderId(ORG_A, ORDER_ID)).thenReturn(Optional.of(ChestOrderDrawEntity.builder().id(10L)
                .orderId(ORDER_ID).chestId(7L).rewardId(32L).chestName("Cofre").rewardName("300 XP")
                .rarity(ChestRarity.RARE).rewardKind(ChestRewardKind.XP).xpAmount(amount)
                .build()));
    }

    private ChestXpCreditPayloadDto publishedXpCredit() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), eq(ORG_A), envelope.capture());
        assertThat(envelope.getValue().eventType()).isEqualTo("CHEST_XP_CREDIT");
        return (ChestXpCreditPayloadDto) envelope.getValue().payload();
    }

    private ChestRewardCreditPayloadDto publishedCredit() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), eq(ORG_A), envelope.capture());
        assertThat(envelope.getValue().eventType()).isEqualTo("CHEST_REWARD_CREDIT");
        return (ChestRewardCreditPayloadDto) envelope.getValue().payload();
    }

    private static AuctionItemSnapshot lives(Integer granted) {
        return AuctionItemSnapshot.builder().templateId("TPL-LIFE").itemName("Vidas").itemType(ItemType.LIFE)
                .livesGranted(granted).build();
    }

    private LifePurchaseConfirmedPayloadDto publishedLife() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), any(), envelope.capture());
        assertThat(envelope.getValue().eventType()).isEqualTo("LIFE_PURCHASE_CONFIRMED");
        return (LifePurchaseConfirmedPayloadDto) envelope.getValue().payload();
    }

    @Test
    @DisplayName("CA5: a life prize is confirmed and publishes the copy's lives after HOLD_CONFIRMED, no offer read")
    void lifePrize_should_publishTheCopysLives(CapturedOutput output) {
        OrderEntity order = chestOrder(ItemType.LIFE, 2);
        givenDraw(lives(2));

        service.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        LifePurchaseConfirmedPayloadDto payload = publishedLife();
        assertThat(payload.quantity()).isEqualTo(2);
        assertThat(payload.studentId()).isEqualTo("student-1");
        assertThat(payload.orderId()).isEqualTo(order.bankOrderId());
        verifyNoInteractions(offerRepository);
        verify(purchaseNoticeService).noticeConfirmed(order);
        assertThat(output.getOut()).doesNotContain("reconcile its sales counter");
    }

    @Test
    @DisplayName("DEC-034: a coins prize is confirmed and asks Accounting for the credit after HOLD_CONFIRMED")
    void coinsPrize_should_publishTheCredit_afterTheCharge(CapturedOutput output) {
        OrderEntity order = chestOrder(null, 1);
        givenCoinsDraw(150);

        service.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        ChestRewardCreditPayloadDto payload = publishedCredit();
        assertThat(payload.amount()).isEqualTo(150);
        assertThat(payload.studentId()).isEqualTo("student-1");
        assertThat(payload.courseId()).isEqualTo("COURSE_PROG4_2026");
        assertThat(payload.orderId()).isEqualTo(order.bankOrderId());
        assertThat(payload.aggregateOrderId()).isEqualTo(ORDER_ID);
        verifyNoInteractions(offerRepository);
        verify(purchaseNoticeService).noticeConfirmed(order);
        assertThat(output.getOut()).doesNotContain("reconcile its sales counter");
    }

    @Test
    @DisplayName("A coins draw with an invalid amount confirms, publishes nothing and asks for reconciliation")
    void coinsWithInvalidAmount_should_skipTheCredit(CapturedOutput output) {
        OrderEntity order = chestOrder(null, 1);
        givenCoinsDraw(0);

        service.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
        assertThat(output.getOut()).contains("Skipping CHEST_REWARD_CREDIT publish", "manual reconciliation required");
    }

    @Test
    @DisplayName("DEC-033: an XP prize is confirmed and asks Roadmap for the XP after HOLD_CONFIRMED")
    void xpPrize_should_publishTheXpCredit_afterTheCharge() {
        OrderEntity order = xpChestOrder();
        givenXpDraw(300);

        service.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        ChestXpCreditPayloadDto payload = publishedXpCredit();
        assertThat(payload.amount()).isEqualTo(300);
        assertThat(payload.studentId()).isEqualTo(XP_STUDENT);
        assertThat(payload.courseId()).isEqualTo(XP_COURSE);
        assertThat(payload.orderId()).isEqualTo(order.bankOrderId());
        assertThat(payload.aggregateOrderId()).isEqualTo(ORDER_ID);
        verifyNoInteractions(offerRepository);
        verify(purchaseNoticeService).noticeConfirmed(order);
    }

    @Test
    @DisplayName("An XP draw with an invalid amount confirms, publishes nothing and asks for reconciliation")
    void xpWithInvalidAmount_should_skipTheCredit(CapturedOutput output) {
        OrderEntity order = xpChestOrder();
        givenXpDraw(null);

        service.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
        assertThat(output.getOut()).contains("Skipping CHEST_XP_CREDIT publish", "manual reconciliation required");
    }

    @Test
    @DisplayName("An XP order whose ids are not UUIDs confirms, publishes nothing and asks for reconciliation")
    void xpWithNonUuidIds_should_skipTheCredit(CapturedOutput output) {
        OrderEntity order = chestOrder(null, 1);
        givenXpDraw(300);

        service.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
        verify(purchaseNoticeService).noticeConfirmed(order);
        assertThat(output.getOut()).contains("Skipping CHEST_XP_CREDIT publish", "is not a UUID",
                "manual reconciliation required");
    }

    @Test
    @DisplayName("The hold reconciliation that finds the XP hold committed confirms and asks for the XP")
    void xpReconciliation_should_publishTheXpCredit_withoutReadingAnOffer() {
        OrderEntity order = xpChestOrder();
        givenXpDraw(300);
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(new BankHoldStatusResponseDto(HOLD_ID,
                ORDER_REF.toString(), "DIRECT_PURCHASE", PRICE, BankHoldStatus.COMMITTED,
                Instant.parse("2026-01-01T00:00:00Z"), null));

        service.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(publishedXpCredit().amount()).isEqualTo(300);
        verify(offerRepository, never()).findById(any());
    }

    @Test
    @DisplayName("The hold reconciliation that finds the coins hold committed confirms and asks for the credit")
    void coinsReconciliation_should_publishTheCredit_withoutReadingAnOffer() {
        OrderEntity order = chestOrder(null, 1);
        givenCoinsDraw(150);
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(new BankHoldStatusResponseDto(HOLD_ID,
                ORDER_REF.toString(), "DIRECT_PURCHASE", PRICE, BankHoldStatus.COMMITTED,
                Instant.parse("2026-01-01T00:00:00Z"), null));

        service.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(publishedCredit().amount()).isEqualTo(150);
        verify(offerRepository, never()).findById(any());
    }

    @Test
    @DisplayName("The hold reconciliation that finds the coins hold released rolls back without any credit")
    void coinsReconciliation_should_rollBack_whenTheHoldWasReleased() {
        OrderEntity order = chestOrder(null, 1);
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(new BankHoldStatusResponseDto(HOLD_ID,
                ORDER_REF.toString(), "DIRECT_PURCHASE", PRICE, BankHoldStatus.RELEASED,
                Instant.parse("2026-01-01T00:00:00Z"), null));

        service.reconcileHoldStatus(ORDER_ID);

        verify(rollbackService).rollback(ORDER_ID, OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
        verify(offerRepository, never()).findById(any());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
    }

    @Test
    @DisplayName("An equipment prize is confirmed with no item event, no units sold and no offer read")
    void equipmentPrize_should_confirmWithoutEvents(CapturedOutput output) {
        OrderEntity order = chestOrder(ItemType.SHIELD, 1);

        service.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
        verifyNoInteractions(offerRepository, drawRepository);
        verify(purchaseNoticeService).noticeConfirmed(order);
        assertThat(output.getOut()).doesNotContain("reconcile its sales counter");
    }

    @Test
    @DisplayName("A life prize with no stored draw still confirms, skips the event and counts it")
    void missingDraw_should_confirmAndCountTheSkip() {
        OrderEntity order = chestOrder(ItemType.LIFE, 1);
        when(drawRepository.findByOrganizationIdAndOrderId(ORG_A, ORDER_ID)).thenReturn(Optional.empty());

        service.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
        verifyNoInteractions(offerRepository);
        Counter counter = meterRegistry.find("market.life_purchase.event_skipped").counter();
        assertThat(counter).isNotNull();
        assertThat(counter.count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("A life prize with invalid lives in the copy confirms and skips the event")
    void invalidLives_should_skipTheEvent() {
        OrderEntity order = chestOrder(ItemType.LIFE, 1);
        givenDraw(lives(0));

        service.applyConfirmResult(ORDER_ID, new BankHoldConfirmResultDto.Confirmed(PRICE));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
    }

    @Test
    @DisplayName("The hold reconciliation that finds the hold committed confirms the life from the copy")
    void reconciliation_should_publishTheCopysLives() {
        OrderEntity order = chestOrder(ItemType.LIFE, 3);
        givenDraw(lives(3));
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(new BankHoldStatusResponseDto(HOLD_ID,
                ORDER_REF.toString(), "DIRECT_PURCHASE", PRICE, BankHoldStatus.COMMITTED,
                Instant.parse("2026-01-01T00:00:00Z"), null));

        service.reconcileHoldStatus(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(publishedLife().quantity()).isEqualTo(3);
        verify(offerRepository, never()).findById(anyLong());
        verify(offerRepository, never()).incrementUnitsSold(any());
    }
}
