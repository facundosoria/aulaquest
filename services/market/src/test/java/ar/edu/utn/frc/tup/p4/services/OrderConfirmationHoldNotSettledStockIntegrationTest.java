package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Integration test (US-5219 T01) pinning the rule recorded as DEC-019 in the
 * team vault, which makes the US-138 T05 design decision CD12 explicit: when
 * an order ends {@code CANCELLED}/{@code HOLD_NOT_SETTLED} the student already
 * holds the item and was not charged, so the unit reserved from a
 * finite-stock offer stays retained. It neither returns to
 * {@code availableStock} nor counts in {@code unitsSold}. The reservation runs
 * through the real {@link OfferStockService} and every value is reloaded from
 * the database, which a Mockito unit test over
 * {@link OrderConfirmationServiceImplTest} cannot prove.
 */
@SpringBootTest
@DisplayName("order-confirmation: a HOLD_NOT_SETTLED cancellation keeps the reserved unit (DEC-019)")
class OrderConfirmationHoldNotSettledStockIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";
    private static final BigDecimal APPLIED_PRICE = new BigDecimal("350.00");
    private static final int TOTAL_STOCK = 10;
    private static final int RESERVED_STOCK = 9;

    @Autowired
    private OrderConfirmationService orderConfirmationService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OfferStockService offerStockService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private BankHoldClient bankHoldClient;

    @MockitoBean
    private BankHoldQueryClient bankHoldQueryClient;

    private CourseCatalogOfferEntity persistFiniteStockOffer() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(350)
                .totalStock(TOTAL_STOCK)
                .availableStock(TOTAL_STOCK)
                .unitsSold(0)
                .active(true)
                .deleted(false)
                .build();
        return offerRepository.save(offer);
    }

    private String reserveOneUnit(Long offerId) {
        Optional<String> reservationId = new TransactionTemplate(transactionManager).execute(
                status -> offerStockService.reserveIfFinite(offerRepository.findById(offerId).orElseThrow()));
        assertTrue(reservationId != null && reservationId.isPresent(),
                "la reserva debe funcionar contra una oferta nueva con stock finito");
        assertEquals(RESERVED_STOCK, offerRepository.findById(offerId).orElseThrow().getAvailableStock(),
                "la reserva debe descontar una unidad antes de cancelar");
        return reservationId.get();
    }

    private OrderEntity persistProvisionedOrder(Long offerId, String reservationId, String holdId) {
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(offerId)
                .appliedPrice(APPLIED_PRICE)
                .status(OrderStatus.ITEM_PROVISIONED)
                .holdId(holdId)
                .stockReservationId(reservationId)
                .idempotencyKey("idemp-hold-not-settled-stock-" + System.nanoTime())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        return orderRepository.save(order);
    }

    @ParameterizedTest(name = "releaseReason={0}")
    @ValueSource(strings = {"ITEM_PROVISION_FAILED", "TTL_EXPIRED"})
    @DisplayName("reconcileHoldStatus: RELEASED cancels and returns the reserved stock")
    void reconcileHoldStatus_shouldReleaseReservedUnit_whenQueryReportsReleased(String releaseReason) {
        Long offerId = persistFiniteStockOffer().getId();
        String reservationId = reserveOneUnit(offerId);
        String holdId = "hld-not-settled-stock-" + System.nanoTime();
        OrderEntity persisted = persistProvisionedOrder(offerId, reservationId, holdId);

        when(bankHoldQueryClient.getHoldStatus(eq(holdId), any())).thenReturn(new BankHoldStatusResponseDto(
                holdId, persisted.bankOrderId(), "DIRECT_PURCHASE", APPLIED_PRICE, BankHoldStatus.RELEASED,
                Instant.now().plusSeconds(300), releaseReason));

        orderConfirmationService.reconcileHoldStatus(persisted.getId());

        OrderEntity order = orderRepository.findByIdAndDeletedFalse(persisted.getId()).orElseThrow();
        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED, order.getCancellationReason());
        CourseCatalogOfferEntity offer = offerRepository.findById(offerId).orElseThrow();
        assertEquals(RESERVED_STOCK + 1, offer.getAvailableStock(),
                "la unidad reservada vuelve al stock disponible (Propuesta C)");
        assertEquals(0, offer.getUnitsSold(),
                "la unidad retenida no cuenta como vendida (DEC-019)");
    }
}
