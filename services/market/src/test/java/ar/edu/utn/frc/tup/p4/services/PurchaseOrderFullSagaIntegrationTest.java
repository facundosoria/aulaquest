package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * End-to-end saga test (Phase 10, rewritten US-138 T07 Phase 8): the real
 * {@code createOrder}/{@code requestHold} chain, from {@code CREATED}
 * through Banco's hold, {@code ITEM_CONFIRMED} and Accounting's
 * {@code ITEM_CREDITED} (mock loopback), driven only through
 * {@link PurchaseOrderService} with a persisted offer and the real
 * {@code @Primary} mock clients. Since T07 (D4 revised), the mock transport
 * is genuinely asynchronous: {@code createOrder} returns {@code 202} before
 * any hold/provision/confirm result is applied (order-creation spec), so
 * every terminal-status assertion here awaits the eventual outcome instead
 * of reading it synchronously right after the call returns.
 */
@SpringBootTest
@DisplayName("US-138 T04/T07: full saga end-to-end, from createOrder through ITEM_CONFIRMED and ITEM_CREDITED")
class PurchaseOrderFullSagaIntegrationTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


    private static final String COURSE_ID = "COURSE_PROG4_2026";

    /**
     * Bounded wait for the saga to reach its terminal status, off the
     * request thread (design Risks: "always use a bounded await, never
     * sleep").
     */
    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(5);

    /**
     * Poll interval for the bounded await.
     */
    private static final Duration AWAIT_POLL_INTERVAL = Duration.ofMillis(50);

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    private Long persistOfferId() {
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

    /**
     * Persists a finite-stock offer (US-138 T06, DoD case 2): a {@code null}
     * {@code availableStock} would make "stock released" vacuous, since
     * {@link ar.edu.utn.frc.tup.p4.services.impl.OfferStockServiceImpl#reserveIfFinite}
     * short-circuits on unlimited stock.
     *
     * @param stock the offer's initial {@code totalStock}/{@code availableStock}
     * @return the persisted offer's id
     */
    private Long persistFiniteStockOfferId(int stock) {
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
                .totalStock(stock)
                .availableStock(stock)
                .build();
        return offerRepository.save(offer).getId();
    }

    /**
     * Awaits, bounded, until the order identified by {@code orderId} reaches
     * one of the given terminal statuses, then returns the reloaded entity.
     *
     * @param orderId persisted order identifier
     * @param terminalStatuses the accepted terminal status(es)
     * @return the reloaded order, once its status matches
     */
    private OrderEntity awaitTerminalStatus(Long orderId, OrderStatus... terminalStatuses) {
        await().atMost(AWAIT_TIMEOUT).pollInterval(AWAIT_POLL_INTERVAL).until(() -> {
            OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
            for (OrderStatus terminal : terminalStatuses) {
                if (reloaded.getStatus() == terminal) {
                    return true;
                }
            }
            return false;
        });
        return orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
    }

    @Test
    @DisplayName("createOrder: the default student's full saga eventually ends at CONFIRMED with a persisted holdId")
    void createOrder_shouldReachItemProvisioned_forDefaultStudent() {
        Long offerId = persistOfferId();
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-full-saga-" + System.nanoTime())
                .build();

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, "usr-student-001", request);

        assertEquals("PROCESSING", response.getStatus());
        Long orderId = Long.valueOf(response.getOrderId());
        OrderEntity reloaded = awaitTerminalStatus(orderId, OrderStatus.CONFIRMED);
        assertEquals(OrderStatus.CONFIRMED, reloaded.getStatus());
        assertNotNull(reloaded.getHoldId());
    }

    @Test
    @DisplayName("createOrder: the insufficient-funds sentinel's full saga eventually ends at "
            + "REJECTED_INSUFFICIENT_FUNDS with the reserved unit released and no hold granted")
    void createOrder_shouldReachRejectedInsufficientFunds_forInsufficientFundsSentinel() {
        Long offerId = persistFiniteStockOfferId(3);
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-full-saga-insufficient-" + System.nanoTime())
                .build();

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID,
                MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID, request);

        assertEquals("PROCESSING", response.getStatus());
        Long orderId = Long.valueOf(response.getOrderId());
        OrderEntity reloaded = awaitTerminalStatus(orderId, OrderStatus.REJECTED_INSUFFICIENT_FUNDS);
        assertEquals(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, reloaded.getStatus());
        assertNotNull(reloaded.getStockReservationId(), "a unit was reserved, so its release below is not vacuous");
        assertNull(reloaded.getHoldId(), "no hold was ever granted, so confirmHold could never be invoked");
        CourseCatalogOfferEntity reloadedOffer = offerRepository.findById(offerId).orElseThrow();
        assertEquals(3, reloadedOffer.getAvailableStock());
    }
}
