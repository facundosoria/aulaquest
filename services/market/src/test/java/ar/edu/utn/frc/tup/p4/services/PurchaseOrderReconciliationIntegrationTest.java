package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.job.BankHoldReconciliationJob;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

/**
 * Integration coverage for the bank hold reconciliation scheduler (change 4).
 * Two concerns need the real Spring context, not a plain Mockito unit test:
 * confirming the job bean is absent under the test profile's kill switch
 * (design "Job toggle"), and proving the "no active transaction during the
 * Banco call" requirement end to end (design Testing Strategy row 10),
 * mirroring {@link OrderHoldServiceTransactionBoundaryIntegrationTest}'s
 * rationale.
 */
@SpringBootTest
class PurchaseOrderReconciliationIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";

    @Autowired(required = false)
    private BankHoldReconciliationJob bankHoldReconciliationJob;

    @Autowired
    private BankHoldReconciliationService reconciliationService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @MockitoBean
    private BankHoldQueryClient bankHoldQueryClient;

    @Test
    @DisplayName("No BankHoldReconciliationJob bean is present under the test profile (enabled=false)")
    void contextLoads_shouldHaveNoJobBean_underTestProfile() {
        assertEquals(null, bankHoldReconciliationJob);
    }

    @Test
    @DisplayName("End to end: a lapsed HOLD_GRANTED order with a RELEASED Banco answer ends EXPIRED, "
            + "stock restored, no active transaction during the Banco call")
    void reconcileLapsedGrantedHolds_shouldExpireOrderAndRestoreStock_withNoActiveTransactionDuringBancoCall() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-recon-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(350)
                .totalStock(1)
                .availableStock(0)
                .active(true)
                .deleted(false)
                .build();
        Long offerId = offerRepository.save(offer).getId();

        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(offerId)
                .appliedPrice(new BigDecimal("350.00"))
                .status(OrderStatus.HOLD_GRANTED)
                .holdId("hld-recon-integration-" + System.nanoTime())
                .holdExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(10))
                .stockReservationId("stk-rsv-recon-integration")
                .idempotencyKey("idemp-recon-" + System.nanoTime())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        Long orderId = orderRepository.save(order).getId();

        AtomicBoolean transactionActiveDuringCall = new AtomicBoolean(true);
        doAnswer((Answer<BankHoldStatusResponseDto>) invocation -> {
            transactionActiveDuringCall.set(TransactionSynchronizationManager.isActualTransactionActive());
            String holdId = invocation.getArgument(0);
            return new BankHoldStatusResponseDto(holdId, String.valueOf(orderId), "PURCHASE",
                    new BigDecimal("350.00"), BankHoldStatus.RELEASED, Instant.now(), null);
        }).when(bankHoldQueryClient).getHoldStatus(anyString(), any());

        reconciliationService.reconcileLapsedGrantedHolds();

        assertFalse(transactionActiveDuringCall.get(),
                "no debe haber una transaccion activa durante la consulta de estado a Banco");
        OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertEquals(OrderStatus.EXPIRED, reloaded.getStatus());
        CourseCatalogOfferEntity reloadedOffer = offerRepository.findById(offerId).orElseThrow();
        assertEquals(1, reloadedOffer.getAvailableStock());
    }
}
