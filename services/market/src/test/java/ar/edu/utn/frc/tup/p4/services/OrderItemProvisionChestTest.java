package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChestOrderDrawRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.ChestOrderPrizes;
import ar.edu.utn.frc.tup.p4.services.impl.ConfirmationDeadlineGuard;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseMembershipCheckTrigger;
import ar.edu.utn.frc.tup.p4.services.impl.ConfirmationDeadlinePolicy;
import ar.edu.utn.frc.tup.p4.services.impl.ItemConfirmedIconPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.ItemProvisionDispatcher;
import ar.edu.utn.frc.tup.p4.services.impl.OrderClosureEffects;
import ar.edu.utn.frc.tup.p4.services.impl.OrderItemProvisionServiceImpl;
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
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Item provision of a chest order (US-12004 T04 / Task #12019): the prize comes from the stored
 * draw, never from an offer (DEC-025 for equipment, DEC-007 for a life).
 */
@ExtendWith(MockitoExtension.class)
class OrderItemProvisionChestTest {

    private static final Long ORDER_ID = 42L;
    private static final String HOLD_ID = "hld-77";

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private ChestOrderDrawRepository drawRepository;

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

    private OrderItemProvisionServiceImpl service;

    private OrderEntity order;

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        ConfirmationDeadlineGuard deadlineGuard = new ConfirmationDeadlineGuard(orderConfirmationService,
                new ConfirmationDeadlinePolicy(Clock.fixed(Instant.now(), ZoneId.systemDefault()), 90, 0.3, 300L),
                purchaseRollbackService, membershipRevalidationService, mock(PurchaseMembershipCheckTrigger.class));
        service = new OrderItemProvisionServiceImpl(orderRepository, offerRepository,
                new ItemProvisionDispatcher(orderEventPublisher, new MessagingProperties(), new ItemConfirmedIconPolicy(true)),
                bankHoldClient, new TransactionTemplate(transactionManager),
                new OrderClosureEffects(offerStockService, purchaseNoticeService), deadlineGuard,
                new ChestOrderPrizes(drawRepository), mock(CreditRetryService.class));
        order = orderAt(OrderStatus.HOLD_GRANTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
    }

    private static OrderEntity orderAt(OrderStatus status) {
        return OrderEntity.builder().id(ORDER_ID).organizationId(ORG_A).orderRef(UUID.randomUUID()).courseId("COURSE_PROG4_2026")
                .studentId("student-1").orderKind(OrderKind.CHEST).chestId(7L).offerName("Cofre")
                .itemType(ItemType.SHIELD).quantity(1).appliedPrice(new BigDecimal("150.00"))
                .status(status).holdId(HOLD_ID).idempotencyKey("k").deleted(false).build();
    }

    private static ChestOrderDrawEntity draw(AuctionItemSnapshot copy) {
        return ChestOrderDrawEntity.builder().id(9L).orderId(ORDER_ID).chestId(7L).rewardId(31L)
                .chestName("Cofre").rewardName(copy.getItemName()).rarity(ChestRarity.EPIC).itemSnapshot(copy).build();
    }

    @Test
    @DisplayName("Equipment: ITEM_CONFIRMED from the copy, with its template id and icon, and no offer read")
    void equipment_should_publishFromTheCopy() {
        when(drawRepository.findByOrganizationIdAndOrderId(ORG_A, ORDER_ID)).thenReturn(Optional.of(draw(AuctionItemSnapshot.builder()
                .templateId("TPL-SHIELD").itemName("Escudo épico").itemType(ItemType.SHIELD).charges(3)
                .iconShape(4).iconVariant("amber").build())));

        service.requestProvision(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISION_REQUESTED);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), any(), envelope.capture());
        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) envelope.getValue().payload();
        assertThat(envelope.getValue().eventType()).isEqualTo("ITEM_CONFIRMED");
        assertThat(payload.catalogItemId()).isEqualTo("TPL-SHIELD");
        assertThat(payload.itemName()).isEqualTo("Escudo épico");
        assertThat(payload.itemType()).isEqualTo(ItemType.SHIELD);
        assertThat(payload.maxCharges()).isEqualTo(3);
        assertThat(payload.iconShape()).isEqualTo(4);
        assertThat(payload.iconVariant()).isEqualTo("amber");
        assertThat(payload.orderId()).isEqualTo(order.bankOrderId());
        assertThat(payload.aggregateOrderId()).isEqualTo(ORDER_ID);
        verifyNoInteractions(offerRepository, orderConfirmationService);
    }

    @Test
    @DisplayName("Life: no ITEM_CONFIRMED, straight to ITEM_PROVISIONED and the hold confirmation")
    void life_should_confirmDirectly() {
        order.setItemType(ItemType.LIFE);
        when(drawRepository.findByOrganizationIdAndOrderId(ORG_A, ORDER_ID)).thenReturn(Optional.of(draw(AuctionItemSnapshot.builder()
                .templateId("TPL-LIFE").itemName("Dos vidas").itemType(ItemType.LIFE).livesGranted(2).build())));

        service.requestProvision(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        verify(orderConfirmationService).confirmOrder(ORDER_ID);
        verifyNoInteractions(orderEventPublisher, offerRepository);
    }

    @Test
    @DisplayName("DEC-033: XP has no ITEM_CONFIRMED either, it goes straight to the hold confirmation")
    void xp_should_confirmDirectly() {
        order.setItemType(null);
        when(drawRepository.findByOrganizationIdAndOrderId(ORG_A, ORDER_ID)).thenReturn(Optional.of(
                ChestOrderDrawEntity.builder().id(10L).organizationId(ORG_A).orderId(ORDER_ID).chestId(7L).rewardId(32L)
                        .chestName("Cofre").rewardName("300 XP").rarity(ChestRarity.RARE)
                        .rewardKind(ChestRewardKind.XP).xpAmount(300).build()));

        service.requestProvision(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        verify(orderConfirmationService).confirmOrder(ORDER_ID);
        verifyNoInteractions(orderEventPublisher, offerRepository);
    }

    @Test
    @DisplayName("DEC-034: coins have no ITEM_CONFIRMED either, they go straight to the hold confirmation")
    void coins_should_confirmDirectly() {
        order.setItemType(null);
        when(drawRepository.findByOrganizationIdAndOrderId(ORG_A, ORDER_ID)).thenReturn(Optional.of(
                ChestOrderDrawEntity.builder().id(9L).organizationId(ORG_A).orderId(ORDER_ID).chestId(7L).rewardId(31L)
                        .chestName("Cofre").rewardName("150 monedas").rarity(ChestRarity.EPIC)
                        .rewardKind(ChestRewardKind.COINS).coinAmount(150).itemValue(150).build()));

        service.requestProvision(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        verify(orderConfirmationService).confirmOrder(ORDER_ID);
        verifyNoInteractions(orderEventPublisher, offerRepository);
    }

    @Test
    @DisplayName("No stored draw: the order is cancelled and its hold released")
    void missingDraw_should_cancelAndReleaseTheHold() {
        when(drawRepository.findByOrganizationIdAndOrderId(ORG_A, ORDER_ID)).thenReturn(Optional.empty());

        service.requestProvision(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.ITEM_PROVISION_FAILED);
        ArgumentCaptor<BankHoldReleaseRequestDto> release = ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        verify(bankHoldClient).releaseHold(any(SagaRouting.class), release.capture());
        assertThat(release.getValue().holdId()).isEqualTo(HOLD_ID);
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
        verifyNoInteractions(offerRepository, offerStockService);
    }

    @Test
    @DisplayName("ITEM_CREDIT_FAILED: cancelled and released without reading an offer or stock")
    void creditFailed_should_cancelAndRelease() {
        order = orderAt(OrderStatus.ITEM_PROVISION_REQUESTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        service.applyItemCreditFailed(ORDER_ID, "INVENTORY_FULL");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.ITEM_CREDIT_FAILED);
        verify(bankHoldClient).releaseHold(any(SagaRouting.class), any(BankHoldReleaseRequestDto.class));
        verify(purchaseNoticeService).noticeFailed(order);
        verifyNoInteractions(offerRepository, offerStockService, drawRepository);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"template", "name"})
    @DisplayName("A copy that cannot be delivered (no template id or no name) is cancelled with its hold released")
    void undeliverableCopy_should_cancelAndReleaseTheHold(String missing) {
        AuctionItemSnapshot.AuctionItemSnapshotBuilder copy = AuctionItemSnapshot.builder()
                .templateId("TPL-SHIELD").itemName("Escudo").itemType(ItemType.SHIELD).charges(3);
        if ("template".equals(missing)) {
            copy.templateId(" ");
        } else {
            copy.itemName(null);
        }
        when(drawRepository.findByOrganizationIdAndOrderId(ORG_A, ORDER_ID)).thenReturn(Optional.of(ChestOrderDrawEntity.builder().id(9L)
                .orderId(ORDER_ID).chestId(7L).rewardId(31L).chestName("Cofre").rewardName("Escudo")
                .rarity(ChestRarity.EPIC).itemSnapshot(copy.build()).build()));

        service.requestProvision(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.ITEM_PROVISION_FAILED);
        verify(bankHoldClient).releaseHold(any(SagaRouting.class), any(BankHoldReleaseRequestDto.class));
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
    }

    @Test
    @DisplayName("AI_CREDITS prize: goes to ITEM_PROVISIONED and confirms directly without publishing ITEM_CONFIRMED")
    void aiCreditsPrize_should_confirmDirectly_withoutItemConfirmed() {
        AuctionItemSnapshot copy = AuctionItemSnapshot.builder()
                .templateId("TPL-AI-CREDITS").itemName("50 Créditos IA").itemType(ItemType.AI_CREDITS)
                .creditsQuantity(50).iconShape(8).iconVariant("azure").build();
        when(drawRepository.findByOrganizationIdAndOrderId(ORG_A, ORDER_ID))
                .thenReturn(Optional.of(draw(copy)));

        service.requestProvision(ORDER_ID);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        verify(orderConfirmationService).confirmOrder(ORDER_ID);
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
        verifyNoInteractions(bankHoldClient, offerRepository, offerStockService);
    }
}
