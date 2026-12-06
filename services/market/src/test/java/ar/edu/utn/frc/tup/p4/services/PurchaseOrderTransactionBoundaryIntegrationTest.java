package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.CohortCutoffResolver;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;

/**
 * Integration test for item 5 / FD4 (reverses AD7): the enrollment HTTP call
 * to the Course service runs with no active database transaction, and the
 * offer-gating + persistence still run inside a single transaction. A plain
 * Mockito unit test over a mocked {@code PlatformTransactionManager} cannot
 * prove this — it needs the real Spring transaction infrastructure.
 */
@SpringBootTest
@DisplayName("Item 5 / FD4: la validacion de inscripcion corre sin transaccion activa; el gating y el save corren en una sola transaccion")
class PurchaseOrderTransactionBoundaryIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @MockitoBean
    private PurchaseValidationService purchaseValidationService;

    @MockitoSpyBean
    private OrderRepository orderRepository;

    /**
     * Stubbed out (US-138 T03): this test's scope is the TX1 boundary around
     * enrollment + gating + save, not the saga's hold step. A real
     * {@code OrderHoldService} would try to reload the mock-saved order
     * (never actually persisted here) and fail with
     * {@code OrderNotFoundException}.
     */
    @MockitoBean
    private OrderHoldService orderHoldService;

    /**
     * Task #9331 decision 19: the purchase reads the cohort cutoff from Cursos
     * before the row lock; stubbed so this test never reaches the network.
     */
    @MockitoBean
    private CohortCutoffResolver cohortCutoffResolver;

    private Long offerId;

    @BeforeEach
    void setUp() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(350)
                .availableStock(5)
                .active(true)
                .deleted(false)
                .build();
        offerId = offerRepository.save(offer).getId();
    }

    @Test
    @DisplayName("La transaccion no esta activa durante la llamada de inscripcion, y si lo esta durante el save")
    void enrollmentRunsWithoutTransaction_andSaveRunsInsideOne() {
        AtomicBoolean transactionActiveDuringEnrollment = new AtomicBoolean(true);
        AtomicBoolean transactionActiveDuringSave = new AtomicBoolean(false);

        doAnswer((Answer<Void>) invocation -> {
            transactionActiveDuringEnrollment.set(TransactionSynchronizationManager.isActualTransactionActive());
            return null;
        }).when(purchaseValidationService).validateStudentCanPurchase(COURSE_ID, STUDENT_ID);

        AtomicBoolean transactionActiveDuringCutoff = new AtomicBoolean(true);
        doAnswer(invocation -> {
            transactionActiveDuringCutoff.set(TransactionSynchronizationManager.isActualTransactionActive());
            return LocalDateTime.of(2100, 1, 1, 3, 0);
        }).when(cohortCutoffResolver).currentCutoff(COURSE_ID);

        doAnswer(invocation -> {
            transactionActiveDuringSave.set(TransactionSynchronizationManager.isActualTransactionActive());
            OrderEntity toSave = invocation.getArgument(0);
            toSave.setId(1L);
            return toSave;
        }).when(orderRepository).save(org.mockito.ArgumentMatchers.any());

        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-tx-boundary-1")
                .build();

        purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, STUDENT_ID, request);

        assertFalse(transactionActiveDuringEnrollment.get(),
                "no debe haber una transaccion activa durante la llamada de inscripcion");
        assertFalse(transactionActiveDuringCutoff.get(),
                "no debe haber una transaccion activa durante la lectura de la fecha de fin de la cohorte");
        assertTrue(transactionActiveDuringSave.get(),
                "debe haber una transaccion activa durante el save de la orden");
    }
}
