package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Integration coverage (Phase 4, repinned US-138 T07 Phase 12/13, D1/D4) for
 * {@link OrderHoldService}: uses the real {@code @Primary}
 * {@link MockBankHoldClient} bean plus a real H2-backed
 * {@link OrderRepository}, so each of the 3 mock sentinels' final persisted
 * status can be proven end-to-end, unlike the Mockito unit tests in
 * {@link OrderHoldServiceImplTest}. Since S2, provisioning is genuinely
 * asynchronous even under the {@code mock} transport (D4/KD2), so every
 * assertion past a granted hold awaits instead of reading synchronously; the
 * rejection/expiry cases complete before reaching provisioning and stay
 * synchronous.
 */
@SpringBootTest
@DisplayName("bank-hold: OrderHoldService integration — each sentinel's persisted end state")
class OrderHoldServiceIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";

    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(5);

    @Autowired
    private OrderHoldService orderHoldService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OfferStockService offerStockService;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }

    private OrderEntity persistCreatedOrder(String studentId) {
        return persistCreatedOrder(studentId, persistUnlimitedStockOffer());
    }

    private OrderEntity persistCreatedOrder(String studentId, Long offerId) {
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(studentId)
                .offerId(offerId)
                .appliedPrice(new BigDecimal("350.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idemp-hold-it-" + studentId + "-" + System.nanoTime())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        return orderRepository.save(order);
    }

    /**
     * Persists a real, unlimited-stock offer (Phase 8): once D8 wires
     * provisioning after a {@code Granted} hold, {@code offerId=1L} alone is
     * no longer safe, since {@code CatalogDataInitializer} never seeds it
     * under the test profile. Every {@code persistCreatedOrder} caller now
     * reads a real, persisted offer through HD6's provisioning lookup.
     *
     * @return the id of the persisted offer
     */
    private Long persistUnlimitedStockOffer() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(350)
                .active(true)
                .deleted(false)
                .build();
        return offerRepository.save(offer).getId();
    }

    /**
     * Persists a finite-stock offer and a {@code CREATED} order that already
     * holds its stock reservation, mirroring what {@code createOrder} (Phase
     * 9) does inside TX1 before handing off to {@link OrderHoldService}
     * (Phase 11.2).
     *
     * @param studentId the mock {@link MockBankHoldClient} sentinel to drive
     *     the hold outcome
     * @return the persisted, already-reserved order
     */
    private OrderEntity persistCreatedOrderWithFiniteStockReservation(String studentId) {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(350)
                .totalStock(1)
                .availableStock(1)
                .active(true)
                .deleted(false)
                .build();
        Long offerId = offerRepository.save(offer).getId();

        // Reservation runs inside its own short transaction (mirroring TX1),
        // since decrementAvailableStock is a @Modifying query that requires
        // an active transaction, and this test method itself has none.
        Optional<String> reservationId = new TransactionTemplate(transactionManager).execute(
                status -> offerStockService.reserveIfFinite(offerRepository.findById(offerId).orElseThrow()));
        assertNotNull(reservationId.orElse(null), "reservation must succeed against a fresh, availableStock=1 offer");

        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(studentId)
                .offerId(offerId)
                .appliedPrice(new BigDecimal("350.00"))
                .status(OrderStatus.CREATED)
                .stockReservationId(reservationId.get())
                .idempotencyKey("idemp-hold-it-stock-" + studentId + "-" + System.nanoTime())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        return orderRepository.save(order);
    }

    @Test
    @DisplayName("requestHold: the insufficient-funds sentinel eventually ends at REJECTED_INSUFFICIENT_FUNDS, no holdId")
    void requestHold_shouldPersistRejectedInsufficientFunds_forInsufficientFundsSentinel() {
        OrderEntity order = persistCreatedOrder(MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID);

        orderHoldService.requestHold(order.getId());

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
            assertEquals(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, reloaded.getStatus());
            assertNull(reloaded.getHoldId());
        });
    }

    @Test
    @DisplayName("requestHold: the unknown-rejection-code sentinel ends at REJECTED with PROVISION_FAILED (HD5 fallback)")
    void requestHold_shouldPersistRejectedInsufficientFunds_forUnknownRejectionSentinel() {
        OrderEntity order = persistCreatedOrder(MockBankHoldClient.UNKNOWN_REJECTION_STUDENT_ID);

        orderHoldService.requestHold(order.getId());

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
            assertEquals(OrderStatus.REJECTED, reloaded.getStatus());
            assertEquals(OrderRejectionReason.PROVISION_FAILED, reloaded.getRejectionReason());
            assertNull(reloaded.getHoldId());
        });
    }

    @Test
    @DisplayName("requestHold: the timeout sentinel eventually ends at EXPIRED, no holdId (HD7)")
    void requestHold_shouldPersistExpired_forTimeoutSentinel() {
        OrderEntity order = persistCreatedOrder(MockBankHoldClient.BANK_TIMEOUT_STUDENT_ID);

        orderHoldService.requestHold(order.getId());

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
            assertEquals(OrderStatus.EXPIRED, reloaded.getStatus());
            assertNull(reloaded.getHoldId());
        });
    }

    @Test
    @DisplayName("requestHold: any other studentId is eventually granted, provisioned and confirmed, "
            + "reaching CONFIRMED with a persisted holdId")
    void requestHold_shouldEventuallyReachConfirmed_forAnyOtherStudent() {
        OrderEntity order = persistCreatedOrder("usr-student-001");

        orderHoldService.requestHold(order.getId());

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
            assertEquals(OrderStatus.CONFIRMED, reloaded.getStatus());
            assertNotNull(reloaded.getHoldId());
        });
    }

    @Test
    @DisplayName("requestHold: rejected confirm with matched PENDING query fully compensates the item purchase")
    void requestHold_shouldEventuallyCompensate_forConfirmFailedSentinel() {
        OrderEntity order = persistCreatedOrder(MockBankHoldClient.CONFIRM_FAILED_STUDENT_ID);

        orderHoldService.requestHold(order.getId());

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
            assertEquals(OrderStatus.CANCELLED, reloaded.getStatus());
            assertEquals(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED, reloaded.getCancellationReason());
            assertNotNull(reloaded.getHoldId());
            assertNotNull(reloaded.getOrderRef());
            assertEquals(1, outboxEventRepository.findByAggregateIdAndEventType(order.getId(),
                    "ITEM_REVOKE_REQUESTED").size());
            assertEquals(1, outboxEventRepository.findByAggregateIdAndEventType(order.getId(),
                    "HOLD_RELEASE_REQUESTED").size());
        });
    }

    // ---- Phase 11.2: finite-stock offer case, decrement + restock end-to-end ----

    @Test
    @DisplayName("requestHold: a finite-stock reservation is eventually restocked when Banco rejects the hold "
            + "(Phase 11.2)")
    void requestHold_shouldRestockOffer_whenFiniteStockReservationIsRejected() {
        OrderEntity order = persistCreatedOrderWithFiniteStockReservation(MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID);
        CourseCatalogOfferEntity reservedOffer = offerRepository.findById(order.getOfferId()).orElseThrow();
        assertEquals(0, reservedOffer.getAvailableStock(), "the reservation must have decremented availableStock to 0");

        orderHoldService.requestHold(order.getId());

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloadedOrder = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
            assertEquals(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, reloadedOrder.getStatus());
            CourseCatalogOfferEntity restockedOffer = offerRepository.findById(order.getOfferId()).orElseThrow();
            assertEquals(1, restockedOffer.getAvailableStock(), "rejection must release the reserved unit back");
        });
    }

    @Test
    @DisplayName("requestHold: a finite-stock reservation is eventually restocked when Banco times out (Phase 11.2)")
    void requestHold_shouldRestockOffer_whenFiniteStockReservationExpires() {
        OrderEntity order = persistCreatedOrderWithFiniteStockReservation(MockBankHoldClient.BANK_TIMEOUT_STUDENT_ID);
        CourseCatalogOfferEntity reservedOffer = offerRepository.findById(order.getOfferId()).orElseThrow();
        assertEquals(0, reservedOffer.getAvailableStock(), "the reservation must have decremented availableStock to 0");

        orderHoldService.requestHold(order.getId());

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloadedOrder = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
            assertEquals(OrderStatus.EXPIRED, reloadedOrder.getStatus());
            CourseCatalogOfferEntity restockedOffer = offerRepository.findById(order.getOfferId()).orElseThrow();
            assertEquals(1, restockedOffer.getAvailableStock(), "expiry must release the reserved unit back");
        });
    }

    @Test
    @DisplayName("requestHold: a finite-stock reservation stays consumed once the item is eventually provisioned "
            + "(Phase 8/11.2)")
    void requestHold_shouldEventuallyKeepStockConsumed_whenFiniteStockReservationIsProvisioned() {
        OrderEntity order = persistCreatedOrderWithFiniteStockReservation("usr-student-001");

        orderHoldService.requestHold(order.getId());

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloadedOrder = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
            assertEquals(OrderStatus.CONFIRMED, reloadedOrder.getStatus());
        });
        CourseCatalogOfferEntity offer = offerRepository.findById(order.getOfferId()).orElseThrow();
        assertEquals(0, offer.getAvailableStock(), "a provisioned item must not restock the offer");
    }
}
