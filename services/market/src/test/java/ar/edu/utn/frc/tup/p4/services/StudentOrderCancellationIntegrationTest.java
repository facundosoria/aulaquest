package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderDetailDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotCancellableException;
import ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end integration tests for student order cancellation (US-9733,
 * Taiga tasks #9741 T07 and #9742 T08).
 *
 * <p>Verifies cancellation across all states, stock restoration, outbox
 * compensations, late Banco hold resolutions, idempotency, foreign
 * access guards, and pessimistic lock synchronization.</p>
 */
@SpringBootTest
@DisplayName("US-9733: Student order cancellation integration tests")
class StudentOrderCancellationIntegrationTest {

    /**
     * Cursos double: the course of the orders is active and the student enrolled.
     */
    @MockitoBean
    private CourseCohortClient courseCohortClient;

    /**
     * Test course identifier.
     */
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    /**
     * Primary student identifier.
     */
    private static final String STUDENT_ID = TestUsers.id("usr-student-001");

    /**
     * Foreign student identifier.
     */
    private static final String OTHER_STUDENT_ID = TestUsers.id("usr-student-999");

    /**
     * Hold release requested event type.
     */
    private static final String EVENT_HOLD_RELEASE = "HOLD_RELEASE_REQUESTED";

    /**
     * Item revoke requested event type.
     */
    private static final String EVENT_ITEM_REVOKE = "ITEM_REVOKE_REQUESTED";

    /**
     * Purchase failed notice event type.
     */
    private static final String EVENT_PURCHASE_FAILED = "PURCHASE_FAILED";

    /**
     * Service under test.
     */
    @Autowired
    private OrderCancellationService cancellationService;

    /**
     * Order hold service to exercise late hold results.
     */
    @Autowired
    private OrderHoldService orderHoldService;

    /**
     * Stock reservation service.
     */
    @Autowired
    private OfferStockService offerStockService;

    /**
     * Order repository.
     */
    @Autowired
    private OrderRepository orderRepository;

    /**
     * Catalog offer repository.
     */
    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    /**
     * Outbox event repository.
     */
    @Autowired
    private OutboxEventRepository outboxEventRepository;

    /**
     * Transaction manager.
     */
    @Autowired
    private PlatformTransactionManager transactionManager;

    /**
     * Web application context for MockMvc setup.
     */
    @Autowired
    private WebApplicationContext webApplicationContext;

    /**
     * MockMvc instance for HTTP endpoint testing.
     */
    private MockMvc mockMvc;

    /**
     * Sets up MockMvc before each test.
     */
    @BeforeEach
    void setUp() {
        CourseCohortClientStub.install(courseCohortClient);
        this.mockMvc = MockMvcBuilders.webAppContextSetup(this.webApplicationContext)
                .apply(springSecurity())
                .build();
    }

    /**
     * Helper to create an order with an active stock reservation.
     *
     * @param student owner student ID
     * @param initialStatus starting order status
     * @param holdId Banco hold ID if applicable
     * @param orderRef canonical UUID if applicable
     * @return persisted order entity
     */
    private OrderEntity createOrderWithReservedStock(
            String student, OrderStatus initialStatus, String holdId, UUID orderRef) {
        return new TransactionTemplate(transactionManager).execute(tx -> {
            CourseCatalogOfferEntity offer = offerRepository.save(
                    CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                            .courseId(COURSE_ID)
                            .templateId("tmpl-" + UUID.randomUUID())
                            .itemType(ItemType.SHIELD)
                            .customName("Shield")
                            .coinPrice(100)
                            .totalStock(1)
                            .availableStock(1)
                            .unitsSold(0)
                            .active(true)
                            .deleted(false)
                            .build());
            String reservationId = offerStockService.reserveIfFinite(offer)
                    .orElseThrow();
            OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .courseId(COURSE_ID)
                    .studentId(student)
                    .offerId(offer.getId())
                    .itemType(ItemType.SHIELD)
                    .offerName("Shield")
                    .quantity(1)
                    .appliedPrice(new BigDecimal("100.00"))
                    .status(initialStatus)
                    .holdId(holdId)
                    .orderRef(orderRef)
                    .stockReservationId(reservationId)
                    .holdExpiresAt(holdId != null
                            ? LocalDateTime.ofInstant(
                                    Instant.now().plusSeconds(300), ZoneOffset.UTC)
                            : null)
                    .idempotencyKey("idemp-" + UUID.randomUUID())
                    .deleted(false)
                    .createdAt(LocalDateTime.now())
                    .updatedAt(LocalDateTime.now())
                    .build();
            return orderRepository.saveAndFlush(order);
        });
    }

    @Test
    @DisplayName("cancelOrder in CREATED releases stock without outbox events")
    void cancelOrder_inCreatedState_shouldCancelAndRestockWithoutOutboxEvents() {
        OrderEntity order = createOrderWithReservedStock(
                STUDENT_ID, OrderStatus.CREATED, null, null);

        OrderDetailDto result = cancellationService.cancelOrder(TestOrganizations.ORG_A, 
                order.getId(), STUDENT_ID);

        assertEquals(OrderStatus.CANCELLED, result.getStatus());
        assertEquals(OrderCancellationReason.CANCELLED_BY_STUDENT,
                result.getCancellationReason());

        OrderEntity reloaded = orderRepository.findById(order.getId()).orElseThrow();
        assertEquals(OrderStatus.CANCELLED, reloaded.getStatus());
        assertEquals(OrderCancellationReason.CANCELLED_BY_STUDENT,
                reloaded.getCancellationReason());
        assertNotNull(reloaded.getStockReservationId());

        CourseCatalogOfferEntity offer = offerRepository.findById(order.getOfferId())
                .orElseThrow();
        assertEquals(1, offer.getAvailableStock());

        List<OutboxEventEntity> holdOutbox = outboxEventRepository
                .findByAggregateIdAndEventType(order.getId(), EVENT_HOLD_RELEASE);
        assertTrue(holdOutbox.isEmpty());

        List<OutboxEventEntity> revokeOutbox = outboxEventRepository
                .findByAggregateIdAndEventType(order.getId(), EVENT_ITEM_REVOKE);
        assertTrue(revokeOutbox.isEmpty());

        List<OutboxEventEntity> failOutbox = outboxEventRepository
                .findByAggregateIdAndEventType(order.getId(), EVENT_PURCHASE_FAILED);
        assertTrue(failOutbox.isEmpty());
    }

    @Test
    @DisplayName("cancelOrder in HOLD_REQUESTED compensates late HOLD_GRANTED")
    void cancelOrder_inHoldRequestedState_shouldCompensateLateHoldGranted() {
        OrderEntity order = createOrderWithReservedStock(
                STUDENT_ID, OrderStatus.HOLD_REQUESTED, null, null);

        OrderDetailDto result = cancellationService.cancelOrder(TestOrganizations.ORG_A, 
                order.getId(), STUDENT_ID);

        assertEquals(OrderStatus.CANCELLED, result.getStatus());
        assertEquals(OrderCancellationReason.CANCELLED_BY_STUDENT,
                result.getCancellationReason());

        CourseCatalogOfferEntity offer = offerRepository.findById(order.getOfferId())
                .orElseThrow();
        assertEquals(1, offer.getAvailableStock());

        List<OutboxEventEntity> initialHoldOutbox = outboxEventRepository
                .findByAggregateIdAndEventType(order.getId(), EVENT_HOLD_RELEASE);
        assertTrue(initialHoldOutbox.isEmpty());

        // Late HOLD_GRANTED arrival
        String lateHoldId = "hld-late-" + UUID.randomUUID();
        orderHoldService.applyHoldResult(order.getId(),
                new BankHoldResultDto.Granted("corr-1", lateHoldId,
                        Instant.now().plusSeconds(300)));

        OrderEntity reloaded = orderRepository.findById(order.getId()).orElseThrow();
        assertEquals(OrderStatus.CANCELLED, reloaded.getStatus());
        assertEquals(lateHoldId, reloaded.getHoldId());

        List<OutboxEventEntity> compensatedOutbox = outboxEventRepository
                .findByAggregateIdAndEventType(order.getId(), EVENT_HOLD_RELEASE);
        assertEquals(1, compensatedOutbox.size());
        assertTrue(compensatedOutbox.get(0).getPayload().contains(lateHoldId));
        assertTrue(compensatedOutbox.get(0).getPayload()
                .contains("PURCHASE_NOT_COMPLETED"));

        // Deduplication on replay
        orderHoldService.applyHoldResult(order.getId(),
                new BankHoldResultDto.Granted("corr-1", lateHoldId,
                        Instant.now().plusSeconds(300)));

        List<OutboxEventEntity> deduplicatedOutbox = outboxEventRepository
                .findByAggregateIdAndEventType(order.getId(), EVENT_HOLD_RELEASE);
        assertEquals(1, deduplicatedOutbox.size());
    }

    @Test
    @DisplayName("cancelOrder in HOLD_GRANTED releases hold and restocks")
    void cancelOrder_inHoldGrantedState_shouldReleaseHoldAndRestock() {
        String holdId = "hld-granted-" + UUID.randomUUID();
        OrderEntity order = createOrderWithReservedStock(
                STUDENT_ID, OrderStatus.HOLD_GRANTED, holdId, null);

        OrderDetailDto result = cancellationService.cancelOrder(TestOrganizations.ORG_A, 
                order.getId(), STUDENT_ID);

        assertEquals(OrderStatus.CANCELLED, result.getStatus());
        assertEquals(OrderCancellationReason.CANCELLED_BY_STUDENT,
                result.getCancellationReason());

        CourseCatalogOfferEntity offer = offerRepository.findById(order.getOfferId())
                .orElseThrow();
        assertEquals(1, offer.getAvailableStock());

        List<OutboxEventEntity> holdOutbox = outboxEventRepository
                .findByAggregateIdAndEventType(order.getId(), EVENT_HOLD_RELEASE);
        assertEquals(1, holdOutbox.size());
        assertTrue(holdOutbox.get(0).getPayload().contains(holdId));
        assertTrue(holdOutbox.get(0).getPayload()
                .contains("PURCHASE_NOT_COMPLETED"));

        List<OutboxEventEntity> revokeOutbox = outboxEventRepository
                .findByAggregateIdAndEventType(order.getId(), EVENT_ITEM_REVOKE);
        assertTrue(revokeOutbox.isEmpty());
    }

    @Test
    @DisplayName("cancelOrder in ITEM_PROVISION_REQUESTED triggers full rollback")
    void cancelOrder_inItemProvisionRequested_shouldTriggerFullRollback() {
        String holdId = "hld-prov-" + UUID.randomUUID();
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = createOrderWithReservedStock(
                STUDENT_ID, OrderStatus.ITEM_PROVISION_REQUESTED, holdId, orderRef);

        OrderDetailDto result = cancellationService.cancelOrder(TestOrganizations.ORG_A, 
                order.getId(), STUDENT_ID);

        assertEquals(OrderStatus.CANCELLED, result.getStatus());
        assertEquals(OrderCancellationReason.CANCELLED_BY_STUDENT,
                result.getCancellationReason());

        CourseCatalogOfferEntity offer = offerRepository.findById(order.getOfferId())
                .orElseThrow();
        assertEquals(1, offer.getAvailableStock());

        List<OutboxEventEntity> holdOutbox = outboxEventRepository
                .findByAggregateIdAndEventType(order.getId(), EVENT_HOLD_RELEASE);
        assertEquals(1, holdOutbox.size());
        assertTrue(holdOutbox.get(0).getPayload().contains(holdId));
        assertTrue(holdOutbox.get(0).getPayload()
                .contains("PURCHASE_NOT_COMPLETED"));

        List<OutboxEventEntity> revokeOutbox = outboxEventRepository
                .findByAggregateIdAndEventType(order.getId(), EVENT_ITEM_REVOKE);
        assertEquals(1, revokeOutbox.size());
        assertTrue(revokeOutbox.get(0).getPayload().contains(orderRef.toString()));
        assertTrue(revokeOutbox.get(0).getPayload()
                .contains("PURCHASE_NOT_COMPLETED"));

        List<OutboxEventEntity> failOutbox = outboxEventRepository
                .findByAggregateIdAndEventType(order.getId(), EVENT_PURCHASE_FAILED);
        assertTrue(failOutbox.isEmpty());
    }

    @Test
    @DisplayName("cancelOrder is idempotent on repeat calls")
    void cancelOrder_idempotent_shouldNotDuplicateCompensations() {
        String holdId = "hld-idemp-" + UUID.randomUUID();
        OrderEntity order = createOrderWithReservedStock(
                STUDENT_ID, OrderStatus.HOLD_GRANTED, holdId, null);

        OrderDetailDto first = cancellationService.cancelOrder(TestOrganizations.ORG_A, 
                order.getId(), STUDENT_ID);
        assertEquals(OrderStatus.CANCELLED, first.getStatus());

        List<OutboxEventEntity> firstOutbox = outboxEventRepository
                .findByAggregateIdAndEventType(order.getId(), EVENT_HOLD_RELEASE);
        assertEquals(1, firstOutbox.size());

        OrderDetailDto second = cancellationService.cancelOrder(TestOrganizations.ORG_A, 
                order.getId(), STUDENT_ID);
        assertEquals(OrderStatus.CANCELLED, second.getStatus());
        assertEquals(OrderCancellationReason.CANCELLED_BY_STUDENT,
                second.getCancellationReason());

        List<OutboxEventEntity> secondOutbox = outboxEventRepository
                .findByAggregateIdAndEventType(order.getId(), EVENT_HOLD_RELEASE);
        assertEquals(1, secondOutbox.size());

        CourseCatalogOfferEntity offer = offerRepository.findById(order.getOfferId())
                .orElseThrow();
        assertEquals(1, offer.getAvailableStock());
    }

    @Test
    @DisplayName("cancelOrder throws 409 conflict when order is past window")
    void cancelOrder_whenPastWindow_shouldThrowOrderNotCancellableException() {
        OrderEntity provOrder = createOrderWithReservedStock(
                STUDENT_ID, OrderStatus.ITEM_PROVISIONED, "hld-past-1", UUID.randomUUID());

        assertThrows(OrderNotCancellableException.class,
                () -> cancellationService.cancelOrder(TestOrganizations.ORG_A, provOrder.getId(), STUDENT_ID));

        OrderEntity confirmedOrder = createOrderWithReservedStock(
                STUDENT_ID, OrderStatus.CONFIRMED, "hld-past-2", UUID.randomUUID());

        assertThrows(OrderNotCancellableException.class,
                () -> cancellationService.cancelOrder(TestOrganizations.ORG_A, confirmedOrder.getId(), STUDENT_ID));
    }

    @Test
    @DisplayName("cancelOrder throws 404 for foreign or nonexistent order")
    void cancelOrder_whenForeignOrNonexistent_shouldThrowResourceNotFound() {
        OrderEntity order = createOrderWithReservedStock(
                STUDENT_ID, OrderStatus.CREATED, null, null);

        assertThrows(OrderNotFoundException.class,
                () -> cancellationService.cancelOrder(TestOrganizations.ORG_A, order.getId(), OTHER_STUDENT_ID));

        assertThrows(OrderNotFoundException.class,
                () -> cancellationService.cancelOrder(TestOrganizations.ORG_A, 999999L, STUDENT_ID));
    }

    @Test
    @DisplayName("cancelOrder handles concurrent callers safely under lock")
    void cancelOrder_concurrentCallers_shouldSynchronizeSafely()
            throws InterruptedException {
        String holdId = "hld-conc-" + UUID.randomUUID();
        OrderEntity order = createOrderWithReservedStock(
                STUDENT_ID, OrderStatus.HOLD_GRANTED, holdId, null);

        int workers = 2;
        CountDownLatch latch = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(workers);

        Callable<OrderDetailDto> task = () -> {
            latch.await();
            return cancellationService.cancelOrder(TestOrganizations.ORG_A, order.getId(), STUDENT_ID);
        };

        List<Future<OrderDetailDto>> futures = new ArrayList<>();
        for (int i = 0; i < workers; i++) {
            futures.add(executor.submit(task));
        }

        latch.countDown();
        executor.shutdown();
        boolean terminated = executor.awaitTermination(5, TimeUnit.SECONDS);
        assertTrue(terminated);

        for (Future<OrderDetailDto> future : futures) {
            try {
                OrderDetailDto dto = future.get();
                assertNotNull(dto);
                assertEquals(OrderStatus.CANCELLED, dto.getStatus());
            } catch (Exception e) {
                // If one thread locked and the other saw the cancelled state,
                // both should produce valid cancelled DTOs.
                throw new AssertionError("Concurrent cancel call failed", e);
            }
        }

        List<OutboxEventEntity> holdOutbox = outboxEventRepository
                .findByAggregateIdAndEventType(order.getId(), EVENT_HOLD_RELEASE);
        assertEquals(1, holdOutbox.size());

        CourseCatalogOfferEntity offer = offerRepository.findById(order.getOfferId())
                .orElseThrow();
        assertEquals(1, offer.getAvailableStock());
    }

    @Test
    @DisplayName("HTTP POST /api/market/orders/{orderId}/cancel integration")
    void cancelOrder_httpEndpoint_shouldReturnOkAndConflictAppropriately()
            throws Exception {
        OrderEntity cancellable = createOrderWithReservedStock(
                STUDENT_ID, OrderStatus.HOLD_REQUESTED, null, null);

        mockMvc.perform(post("/api/market/orders/{orderId}/cancel", cancellable.getId())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancellation_reason")
                        .value("CANCELLED_BY_STUDENT"));

        // Idempotent repeat
        mockMvc.perform(post("/api/market/orders/{orderId}/cancel", cancellable.getId())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        // Conflict when not cancellable
        OrderEntity uncancellable = createOrderWithReservedStock(
                STUDENT_ID, OrderStatus.ITEM_PROVISIONED, "hld-uncancel", UUID.randomUUID());

        mockMvc.perform(post("/api/market/orders/{orderId}/cancel", uncancellable.getId())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type")
                        .value("https://tpi.utn.frc/errors/order-not-cancellable"))
                .andExpect(jsonPath("$.status").value(409));

        // 404 for foreign order
        mockMvc.perform(post("/api/market/orders/{orderId}/cancel", uncancellable.getId())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, OTHER_STUDENT_ID)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isNotFound());
    }
}
