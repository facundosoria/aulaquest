package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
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

/**
 * Integration coverage (Phase 9, repinned US-138 T07 Phase 12/13, D1/D4) for
 * {@link OrderItemProvisionService}, driven end-to-end through
 * {@link OrderHoldService#requestHold} (D8), using the {@code mock}
 * transport (whose loopback answers {@code ITEM_CONFIRMED} with
 * {@code ITEM_CREDITED}) and a real H2-backed {@link OrderRepository}.
 * Since S2, provisioning is genuinely asynchronous
 * even under the {@code mock} transport (D4/KD2): the mock loopback delivers
 * its reply on {@code sagaLoopbackExecutor}, strictly after {@code requestHold}
 * returns, so every terminal-state assertion awaits instead of reading
 * synchronously.
 */
@SpringBootTest
@DisplayName("item-provisioning: OrderItemProvisionService integration — each sentinel's eventual persisted end state")
class OrderItemProvisionServiceIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";

    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(5);

    private static final Long MISSING_OFFER_ID = 999_999L;

    @MockitoBean
    private CourseCohortClient courseCohortClient;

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

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }

    private Long persistUnlimitedStockOffer() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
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
        return offerRepository.save(offer).getId();
    }

    private OrderEntity persistCreatedOrder(String studentId, Long offerId) {
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(studentId)
                .offerId(offerId)
                .appliedPrice(new BigDecimal("350.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idemp-provision-it-" + studentId + "-" + System.nanoTime())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        return orderRepository.save(order);
    }

    private OrderEntity persistCreatedOrderWithFiniteStockReservation(String studentId) {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(350)
                .charges(3)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .totalStock(1)
                .availableStock(1)
                .active(true)
                .deleted(false)
                .build();
        Long offerId = offerRepository.save(offer).getId();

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
                .idempotencyKey("idemp-provision-it-stock-" + studentId + "-" + System.nanoTime())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        return orderRepository.save(order);
    }

    @Test
    @DisplayName("requestHold: the default student is eventually granted, provisioned and confirmed, "
            + "reaching CONFIRMED with a holdId")
    void requestHold_shouldEventuallyReachConfirmed_forDefaultStudent() {
        OrderEntity order = persistCreatedOrder("usr-student-001", persistUnlimitedStockOffer());

        orderHoldService.requestHold(order.getId());

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
            assertEquals(OrderStatus.CONFIRMED, reloaded.getStatus());
            assertNotNull(reloaded.getHoldId());
        });
    }

    @Test
    @DisplayName("requestHold: a finite-stock offer eventually stays consumed (availableStock=0) once provisioned")
    void requestHold_shouldEventuallyKeepFiniteStockConsumed_whenProvisioned() {
        OrderEntity order = persistCreatedOrderWithFiniteStockReservation("usr-student-001");

        orderHoldService.requestHold(order.getId());

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
            assertEquals(OrderStatus.CONFIRMED, reloaded.getStatus());
        });
        CourseCatalogOfferEntity offer = offerRepository.findById(order.getOfferId()).orElseThrow();
        assertEquals(0, offer.getAvailableStock(), "a provisioned item must not restock the offer");
    }

    @Test
    @DisplayName("requestHold: an order whose offer no longer exists eventually compensates to CANCELLED "
            + "with ITEM_PROVISION_FAILED (OFFER_NOT_FOUND)")
    void requestHold_shouldEventuallyPersistCancelled_whenOfferIsMissing() {
        OrderEntity order = persistCreatedOrder("usr-student-001", MISSING_OFFER_ID);

        orderHoldService.requestHold(order.getId());

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
            assertEquals(OrderStatus.CANCELLED, reloaded.getStatus());
            assertEquals(OrderCancellationReason.ITEM_PROVISION_FAILED, reloaded.getCancellationReason());
        });
    }
}
