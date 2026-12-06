package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.OrderHoldSyncClient;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldConfirmRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldResult;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * Transaction boundary integration tests for the synchronous transport
 * ({@code market.holds.orders.transport=mock}). Proves that NO database
 * transaction is active during {@link OrderHoldSyncClient#createHold}
 * and {@link OrderHoldSyncClient#confirmHold} calls.
 */
@SpringBootTest
@TestPropertySource(properties = {
        "market.holds.orders.transport=mock",
        "market.chests.coin-prizes.enabled=true"
})
@DisplayName("order-holds sync: transaction boundary tests for createHold and confirmHold")
class OrderHoldSyncTransactionBoundaryIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";
    private static final BigDecimal APPLIED_PRICE = new BigDecimal("350.00");

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private OrderHoldService orderHoldService;

    @Autowired
    private OrderConfirmationService orderConfirmationService;

    @Autowired
    private OrderItemProvisionService orderItemProvisionService;

    @Autowired
    private PurchaseMembershipCheckService purchaseMembershipCheckService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @MockitoSpyBean
    private OrderHoldSyncClient orderHoldSyncClient;

    @MockitoBean
    private BankHoldClient bankHoldClient;

    @BeforeEach
    void setUpStubs() {
        CourseCohortClientStub.install(courseCohortClient);
    }

    private Long persistOffer(ItemType itemType) {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-" + itemType.name().toLowerCase())
                .itemType(itemType)
                .customName("Test Offer " + itemType.name())
                .coinPrice(350)
                .livesGranted(itemType == ItemType.LIFE ? 2 : null)
                .charges(itemType == ItemType.SHIELD ? 3 : null)
                .active(true)
                .deleted(false)
                .build();
        return offerRepository.save(offer).getId();
    }

    private OrderEntity persistOrder(Long offerId, OrderStatus status) {
        OrderEntity order = OrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(offerId)
                .appliedPrice(APPLIED_PRICE)
                .status(status)
                .orderRef(UUID.randomUUID())
                .idempotencyKey("idemp-sync-tx-" + System.nanoTime())
                .deleted(false)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        OrderEntity saved = orderRepository.save(order);
        if (status != OrderStatus.CREATED) {
            OrderHoldResult.Granted granted = (OrderHoldResult.Granted) orderHoldSyncClient.createHold(
                    new OrderHoldCreateRequest(TestOrganizations.ORG_A, COURSE_ID, UUID.randomUUID(),
                            STUDENT_ID, saved.getOrderRef(), APPLIED_PRICE));
            saved.setHoldId(granted.holdId().toString());
            saved = orderRepository.save(saved);
        }
        return saved;
    }

    @Test
    @DisplayName("requestHold: no database transaction is active while createHold runs")
    void requestHold_shouldCallCreateHold_withNoActiveTransaction() {
        Long offerId = persistOffer(ItemType.SHIELD);
        OrderEntity order = persistOrder(offerId, OrderStatus.CREATED);

        AtomicBoolean transactionActiveDuringCall = new AtomicBoolean(true);
        doAnswer(invocation -> {
            transactionActiveDuringCall.set(TransactionSynchronizationManager.isActualTransactionActive());
            return invocation.callRealMethod();
        }).when(orderHoldSyncClient).createHold(any(OrderHoldCreateRequest.class));

        orderHoldService.requestHold(order.getId());

        assertFalse(transactionActiveDuringCall.get(),
                "no debe haber una transaccion activa durante la llamada sincrónica createHold");
        OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
        assertNotNull(reloaded.getHoldId());
        // The provisioning hop runs off the calling thread: requestHold returns at HOLD_GRANTED.
        assertNotEquals(OrderStatus.HOLD_REQUESTED, reloaded.getStatus());
    }

    @Test
    @DisplayName("confirmOrder: no database transaction is active while confirmHold runs")
    void confirmOrder_shouldCallConfirmHold_withNoActiveTransaction() {
        Long offerId = persistOffer(ItemType.SHIELD);
        OrderEntity order = persistOrder(offerId, OrderStatus.ITEM_PROVISIONED);

        AtomicBoolean transactionActiveDuringCall = new AtomicBoolean(true);
        doAnswer(invocation -> {
            transactionActiveDuringCall.set(TransactionSynchronizationManager.isActualTransactionActive());
            return invocation.callRealMethod();
        }).when(orderHoldSyncClient).confirmHold(any(OrderHoldConfirmRequest.class));

        orderConfirmationService.confirmOrder(order.getId());

        assertFalse(transactionActiveDuringCall.get(),
                "no debe haber una transaccion activa durante la llamada sincrónica confirmHold");
        OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
        assertEquals(OrderStatus.CONFIRMED, reloaded.getStatus());
    }

    @Test
    @DisplayName("requestProvision for LIFE: no database transaction is active while confirmHold runs")
    void requestProvision_forLife_shouldCallConfirmHold_withNoActiveTransaction() {
        Long offerId = persistOffer(ItemType.LIFE);
        OrderEntity order = persistOrder(offerId, OrderStatus.HOLD_GRANTED);

        AtomicBoolean transactionActiveDuringCall = new AtomicBoolean(true);
        doAnswer(invocation -> {
            transactionActiveDuringCall.set(TransactionSynchronizationManager.isActualTransactionActive());
            return invocation.callRealMethod();
        }).when(orderHoldSyncClient).confirmHold(any(OrderHoldConfirmRequest.class));

        orderItemProvisionService.requestProvision(order.getId());

        assertFalse(transactionActiveDuringCall.get(),
                "no debe haber una transaccion activa durante la confirmacion sincronica de LIFE");
        OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
        assertEquals(OrderStatus.CONFIRMED, reloaded.getStatus());
    }

    @Test
    @DisplayName("checkAndConfirm for equipment: no database transaction is active while confirmHold runs")
    void checkAndConfirm_shouldCallConfirmHold_withNoActiveTransaction() {
        Long offerId = persistOffer(ItemType.SHIELD);
        OrderEntity order = persistOrder(offerId, OrderStatus.ITEM_PROVISIONED);
        order.markMembershipCheckPending();
        orderRepository.save(order);

        AtomicBoolean transactionActiveDuringCall = new AtomicBoolean(true);
        doAnswer(invocation -> {
            transactionActiveDuringCall.set(TransactionSynchronizationManager.isActualTransactionActive());
            return invocation.callRealMethod();
        }).when(orderHoldSyncClient).confirmHold(any(OrderHoldConfirmRequest.class));

        purchaseMembershipCheckService.checkAndConfirm(order.getId());

        assertFalse(transactionActiveDuringCall.get(),
                "no debe haber una transaccion activa durante la confirmacion tras check de membresia");
        OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(order.getId()).orElseThrow();
        assertEquals(OrderStatus.CONFIRMED, reloaded.getStatus());
    }
}
