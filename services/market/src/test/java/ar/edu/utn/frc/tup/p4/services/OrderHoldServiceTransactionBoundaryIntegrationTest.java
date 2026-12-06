package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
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
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * Integration test (Phase 4, repinned US-138 T07 Phase 15, D1) proving
 * {@code OrderHoldServiceImpl.requestHold} is now a single transaction:
 * unlike the pre-T07 synchronous Banco call, a database transaction IS
 * active while {@link BankHoldClient#requestHold} runs, since it is now an
 * outbox write inside that same transaction (design "the existing
 * *TransactionBoundaryIntegrationTests invert to 'active transaction during
 * port write'"). A plain Mockito unit test over a mocked
 * {@code PlatformTransactionManager} (as in {@link OrderHoldServiceImplTest})
 * cannot prove this — it needs the real Spring transaction infrastructure.
 */
@SpringBootTest
@DisplayName("bank-hold: a database transaction is active while the hold-request outbox write runs")
class OrderHoldServiceTransactionBoundaryIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";

    @Autowired
    private OrderHoldService orderHoldService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @MockitoBean
    private BankHoldClient bankHoldClient;

    @Test
    @DisplayName("requestHold: a database transaction is active at the moment the outbox write (BankHoldClient call) runs")
    void requestHold_shouldCallBankHoldClient_withAnActiveTransaction() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(350)
                .active(true)
                .deleted(false)
                .build();
        Long offerId = offerRepository.save(offer).getId();

        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(offerId)
                .appliedPrice(new BigDecimal("350.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idemp-hold-tx-boundary-" + System.nanoTime())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        Long orderId = orderRepository.save(order).getId();

        AtomicBoolean transactionActiveDuringCall = new AtomicBoolean(false);
        doAnswer((Answer<Void>) invocation -> {
            transactionActiveDuringCall.set(TransactionSynchronizationManager.isActualTransactionActive());
            return null;
        }).when(bankHoldClient).requestHold(any(SagaRouting.class), any(BankHoldRequestDto.class));

        orderHoldService.requestHold(orderId);

        assertTrue(transactionActiveDuringCall.get(),
                "debe haber una transaccion activa durante la escritura del comando de hold en el outbox");
        OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertEquals(OrderStatus.HOLD_REQUESTED, reloaded.getStatus());
    }
}
