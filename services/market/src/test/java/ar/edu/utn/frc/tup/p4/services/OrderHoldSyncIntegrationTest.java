package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditedEventHandler;
import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockOrderHoldSyncClient;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldNotFoundException;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * End-to-end integration tests with {@code market.holds.orders.transport=mock} for:
 * <ul>
 *   <li>Direct purchase of a LIFE item reaching {@code CONFIRMED} within the request.</li>
 *   <li>Equipment purchase reaching {@code ITEM_PROVISION_REQUESTED} and then {@code CONFIRMED}
 *       after {@code ITEM_CREDITED}.</li>
 *   <li>Insufficient funds reaching {@code REJECTED_INSUFFICIENT_FUNDS}.</li>
 *   <li>Student cancellation releasing the hold via outbox.</li>
 *   <li>UNKNOWN create call staying at {@code HOLD_REQUESTED} and recovered to {@code CONFIRMED}
 *       by timeout job when Accounting reports PENDING hold.</li>
 *   <li>UNKNOWN create call staying at {@code HOLD_REQUESTED} and expired when Accounting reports no hold.</li>
 * </ul>
 */
@SpringBootTest
@TestPropertySource(properties = {
        "market.holds.orders.transport=mock",
        "purchase.hold-request-timeout.query-accounting=true",
        "market.chests.coin-prizes.enabled=true"
})
@DisplayName("order-holds sync: saga integration tests with transport=mock")
class OrderHoldSyncIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";
    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration AWAIT_POLL_INTERVAL = Duration.ofMillis(50);

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @MockitoBean
    private GatewayCourseLifeParametersClient courseLifeParametersClient;

    /**
     * Swallows the mock loopback's simulated ITEM_CREDITED: provisioning now runs off the request
     * thread, and an automatic credit would race the equipment tests past ITEM_PROVISION_REQUESTED.
     * They credit the item explicitly with {@code applyItemCredited}.
     */
    @MockitoBean
    private AccountingItemCreditedEventHandler accountingItemCreditedEventHandler;

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private OrderItemProvisionService orderItemProvisionService;

    @Autowired
    private OrderCancellationService orderCancellationService;

    @Autowired
    private HoldRequestTimeoutService holdRequestTimeoutService;

    @MockitoSpyBean
    private BankHoldQueryClient bankHoldQueryClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @BeforeEach
    void setUpStubs() {
        CourseCohortClientStub.install(courseCohortClient);
        when(courseLifeParametersClient.getMaxLives(anyString())).thenReturn(3);
    }

    private Long persistOffer(ItemType itemType, int stock) {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-" + itemType.name().toLowerCase() + "-" + System.nanoTime())
                .itemType(itemType)
                .customName("Sync Offer " + itemType.name())
                .coinPrice(150)
                .charges(itemType == ItemType.SHIELD ? 3 : null)
                .livesGranted(itemType == ItemType.LIFE ? 1 : null)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .totalStock(stock)
                .availableStock(stock)
                .active(true)
                .deleted(false)
                .build();
        return offerRepository.save(offer).getId();
    }

    private List<OutboxEventEntity> outboxEvents(Long orderId, String eventType) {
        return outboxEventRepository.findAll().stream()
                .filter(event -> Objects.equals(orderId, event.getAggregateId())
                        && eventType.equals(event.getEventType()))
                .toList();
    }

    @Test
    @DisplayName("Direct purchase of LIFE item reaches CONFIRMED within the request and writes no hold outbox events")
    void directPurchase_lifeItem_reachesConfirmedWithinRequest() {
        Long offerId = persistOffer(ItemType.LIFE, 10);
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-sync-life-" + System.nanoTime())
                .build();

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(
                TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        assertEquals("PROCESSING", response.getStatus());
        Long orderId = Long.valueOf(response.getOrderId());

        awaitStatus(orderId, OrderStatus.CONFIRMED);
        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertNotNull(order.getHoldId());

        assertThat(outboxEvents(orderId, "HOLD_CREATE_REQUESTED")).isEmpty();
        assertThat(outboxEvents(orderId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
        assertThat(outboxEvents(orderId, "LIFE_PURCHASE_CONFIRMED")).hasSize(1);
        assertThat(outboxEvents(orderId, "PURCHASE_CONFIRMED")).hasSize(1);
    }

    @Test
    @DisplayName("Direct purchase of equipment reaches ITEM_PROVISION_REQUESTED within request, then CONFIRMED after ITEM_CREDITED")
    void directPurchase_equipment_reachesItemProvisionRequested_thenConfirmedAfterItemCredited() {
        Long offerId = persistOffer(ItemType.SHIELD, 10);
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-sync-equip-" + System.nanoTime())
                .build();

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(
                TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        assertEquals("PROCESSING", response.getStatus());
        Long orderId = Long.valueOf(response.getOrderId());

        awaitStatus(orderId, OrderStatus.ITEM_PROVISION_REQUESTED);
        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertNotNull(order.getHoldId());

        assertThat(outboxEvents(orderId, "HOLD_CREATE_REQUESTED")).isEmpty();
        assertThat(outboxEvents(orderId, "ITEM_CONFIRMED")).hasSize(1);

        orderItemProvisionService.applyItemCredited(orderId);

        await().atMost(AWAIT_TIMEOUT).pollInterval(AWAIT_POLL_INTERVAL).until(() ->
                orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow().getStatus() == OrderStatus.CONFIRMED
        );

        OrderEntity confirmedOrder = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertEquals(OrderStatus.CONFIRMED, confirmedOrder.getStatus());
        assertThat(outboxEvents(orderId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
        assertThat(outboxEvents(orderId, "PURCHASE_CONFIRMED")).hasSize(1);
    }

    @Test
    @DisplayName("Direct purchase with insufficient funds reaches REJECTED_INSUFFICIENT_FUNDS and restores stock")
    void directPurchase_insufficientFunds_endsInRejectedInsufficientFunds_andReleasesStock() {
        Long offerId = persistOffer(ItemType.SHIELD, 5);
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-sync-insufficient-" + System.nanoTime())
                .build();

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(
                TestOrganizations.ORG_A, COURSE_ID, MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID, request);

        assertEquals("PROCESSING", response.getStatus());
        Long orderId = Long.valueOf(response.getOrderId());

        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertEquals(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, order.getStatus());
        assertNull(order.getHoldId());

        CourseCatalogOfferEntity reloadedOffer = offerRepository.findById(offerId).orElseThrow();
        assertEquals(5, reloadedOffer.getAvailableStock());

        assertThat(outboxEvents(orderId, "HOLD_CREATE_REQUESTED")).isEmpty();
        assertThat(outboxEvents(orderId, "PURCHASE_FAILED")).hasSize(1);
    }

    @Test
    @DisplayName("Student cancellation of equipment order at ITEM_PROVISION_REQUESTED cancels and releases hold via outbox")
    void directPurchase_equipment_cancellation_releasesHold() {
        Long offerId = persistOffer(ItemType.SHIELD, 5);
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-sync-cancel-" + System.nanoTime())
                .build();

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(
                TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        Long orderId = Long.valueOf(response.getOrderId());
        awaitStatus(orderId, OrderStatus.ITEM_PROVISION_REQUESTED);

        OrderDetailDto cancelled = orderCancellationService.cancelOrder(TestOrganizations.ORG_A, orderId, STUDENT_ID);
        assertEquals(OrderStatus.CANCELLED, cancelled.getStatus());

        OrderEntity reloadedOrder = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertEquals(OrderStatus.CANCELLED, reloadedOrder.getStatus());
        assertEquals(OrderCancellationReason.CANCELLED_BY_STUDENT, reloadedOrder.getCancellationReason());

        assertThat(outboxEvents(orderId, "HOLD_RELEASE_REQUESTED")).hasSize(1);
        assertThat(outboxEvents(orderId, "ITEM_REVOKE_REQUESTED")).hasSize(1);
        assertThat(outboxEvents(orderId, "HOLD_CREATE_REQUESTED")).isEmpty();
        assertThat(outboxEvents(orderId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
    }

    @Test
    @DisplayName("A purchase whose create call ends UNKNOWN stays in HOLD_REQUESTED and is recovered to CONFIRMED by timeout job")
    void directPurchase_createEndsUnknown_recoveredWhenMockReportsPendingHold() {
        Long offerId = persistOffer(ItemType.LIFE, 10);
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-sync-recovery-grant-" + System.nanoTime())
                .build();

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(
                TestOrganizations.ORG_A, COURSE_ID, MockOrderHoldSyncClient.BANK_TIMEOUT_STUDENT_ID, request);

        assertEquals("PROCESSING", response.getStatus());
        Long orderId = Long.valueOf(response.getOrderId());

        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertEquals(OrderStatus.HOLD_REQUESTED, order.getStatus());
        assertNull(order.getHoldId());

        // Simulate elapsed time exceeding timeout-seconds cutoff
        LocalDateTime past = LocalDateTime.now().minusSeconds(400);
        jdbcTemplate.update("UPDATE orders SET created_at = ?, updated_at = ? WHERE id = ?",
                past, past, orderId);
        entityManager.clear();

        // Timeout job runs, queries Accounting mock which reports PENDING hold, and recovers order to CONFIRMED
        holdRequestTimeoutService.expireTimedOutHoldRequests();

        OrderEntity recoveredOrder = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertEquals(OrderStatus.CONFIRMED, recoveredOrder.getStatus());
        assertNotNull(recoveredOrder.getHoldId());

        assertThat(outboxEvents(orderId, "HOLD_CREATE_REQUESTED")).isEmpty();
        assertThat(outboxEvents(orderId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
        assertThat(outboxEvents(orderId, "LIFE_PURCHASE_CONFIRMED")).hasSize(1);
        assertThat(outboxEvents(orderId, "PURCHASE_CONFIRMED")).hasSize(1);
    }

    @Test
    @DisplayName("A purchase whose create call ends UNKNOWN stays in HOLD_REQUESTED and is expired when mock reports no hold")
    void directPurchase_createEndsUnknown_expiredWhenMockReportsNoHold() {
        Long offerId = persistOffer(ItemType.LIFE, 5);
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-sync-recovery-expire-" + System.nanoTime())
                .build();

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(
                TestOrganizations.ORG_A, COURSE_ID, MockOrderHoldSyncClient.BANK_TIMEOUT_STUDENT_ID, request);

        assertEquals("PROCESSING", response.getStatus());
        Long orderId = Long.valueOf(response.getOrderId());

        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertEquals(OrderStatus.HOLD_REQUESTED, order.getStatus());
        assertNull(order.getHoldId());

        CourseCatalogOfferEntity reservedOffer = offerRepository.findById(offerId).orElseThrow();
        assertEquals(4, reservedOffer.getAvailableStock());

        // Simulate elapsed time exceeding timeout-seconds cutoff
        LocalDateTime past = LocalDateTime.now().minusSeconds(400);
        jdbcTemplate.update("UPDATE orders SET created_at = ?, updated_at = ? WHERE id = ?",
                past, past, orderId);
        entityManager.clear();

        // Accounting mock reports no hold for this order
        doThrow(new BankHoldNotFoundException("Hold not found for order"))
                .when(bankHoldQueryClient).getHoldByOrder(eq(COURSE_ID), any(), eq(order.bankOrderId()), any());

        // Timeout job runs, sees 404 from Accounting, and expires the order restoring stock
        holdRequestTimeoutService.expireTimedOutHoldRequests();

        OrderEntity expiredOrder = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertEquals(OrderStatus.EXPIRED, expiredOrder.getStatus());

        CourseCatalogOfferEntity reloadedOffer = offerRepository.findById(offerId).orElseThrow();
        assertEquals(5, reloadedOffer.getAvailableStock());

        assertThat(outboxEvents(orderId, "HOLD_CREATE_REQUESTED")).isEmpty();
        assertThat(outboxEvents(orderId, "HOLD_CONFIRM_REQUESTED")).isEmpty();
        assertThat(outboxEvents(orderId, "PURCHASE_FAILED")).hasSize(1);
    }

    private void awaitStatus(Long orderId, OrderStatus expected) {
        await().atMost(AWAIT_TIMEOUT).pollInterval(AWAIT_POLL_INTERVAL).untilAsserted(() ->
                assertEquals(expected, orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow().getStatus()));
    }
}
