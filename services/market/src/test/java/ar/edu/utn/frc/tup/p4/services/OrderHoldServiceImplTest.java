package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.ItemRevokeClient;
import ar.edu.utn.frc.tup.p4.clients.OrderHoldIdempotencyKeyGenerator;
import ar.edu.utn.frc.tup.p4.clients.OrderHoldSyncClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldResult;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.OrderItemProvisionService;
import ar.edu.utn.frc.tup.p4.services.impl.OrderClosureEffects;
import ar.edu.utn.frc.tup.p4.services.impl.OrderHoldServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.OrderHoldSettings;
import ar.edu.utn.frc.tup.p4.services.impl.OrderProvisionTrigger;
import ar.edu.utn.frc.tup.p4.services.impl.OrderHoldSyncSupport;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseRollbackServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseReviewService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link OrderHoldServiceImpl} (Phase 2, HD2-HD7; US-138
 * T07, design D1: {@code requestHold} repinned to a single transaction
 * writing a fire-and-forget outbox command; the D2 chain-trigger hop moves
 * to {@code AccountingHoldEventHandler}, Phase 16). Follows the FD4-style
 * pattern: a real {@link TransactionTemplate} over a mocked
 * {@link PlatformTransactionManager}, so the programmatic transaction
 * boundary code path is actually exercised.
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class OrderHoldServiceImplTest {

    private static final Long ORDER_ID = 42L;
    private static final UUID ORDER_REF = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private BankHoldClient bankHoldClient;

    @Mock
    private ItemRevokeClient itemRevokeClient;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    @Mock
    private PurchaseReviewService reviewService;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private OfferStockService offerStockService;

    @Mock
    private PurchaseNoticeService purchaseNoticeService;

    @Mock
    private AiCreditOrderService aiCreditOrderService;

    private OrderHoldServiceImpl orderHoldService;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));

        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        OrderClosureEffects closure = new OrderClosureEffects(offerStockService, purchaseNoticeService);
        PurchaseRollbackService rollback = new PurchaseRollbackServiceImpl(orderRepository, bankHoldClient,
                transactionTemplate, closure, itemRevokeClient, offerRepository, reviewService, null);
        orderHoldService = new OrderHoldServiceImpl(orderRepository, bankHoldClient, transactionTemplate,
                closure, rollback, offerRepository, null);
    }

    private OrderEntity orderAt(OrderStatus status) {
        return orderAt(status, null);
    }

    private OrderEntity orderAt(OrderStatus status, String stockReservationId) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .orderRef(ORDER_REF)
                .itemType(ItemType.SHIELD)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(7L)
                .appliedPrice(new BigDecimal("350.00"))
                .status(status)
                .stockReservationId(stockReservationId)
                .idempotencyKey("idemp-1234")
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
    }

    private OrderEntity orderAtCancelled(OrderCancellationReason reason) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .orderRef(ORDER_REF)
                .itemType(ItemType.SHIELD)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(7L)
                .appliedPrice(new BigDecimal("350.00"))
                .status(OrderStatus.CANCELLED)
                .cancellationReason(reason)
                .idempotencyKey("idemp-1234")
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
    }

    private OrderEntity orderAtExpired() {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .orderRef(ORDER_REF)
                .itemType(ItemType.SHIELD)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(7L)
                .appliedPrice(new BigDecimal("350.00"))
                .status(OrderStatus.EXPIRED)
                .idempotencyKey("idemp-1234")
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
    }

    // ---- 15.3/15.4 (D1): requestHold is one transaction: transition + outbox write, no D2 hop ----

    @Test
    @DisplayName("requestHold: one transaction transitions CREATED -> HOLD_REQUESTED and writes the outbox command "
            + "with the fixed-contract, placeholder-orderType request")
    void requestHold_shouldTransitionToHoldRequested_andWriteOutboxCommand() {
        OrderEntity order = orderAt(OrderStatus.CREATED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.requestHold(ORDER_ID);

        assertEquals(OrderStatus.HOLD_REQUESTED, order.getStatus());
        ArgumentCaptor<SagaRouting> routingCaptor = ArgumentCaptor.forClass(SagaRouting.class);
        ArgumentCaptor<BankHoldRequestDto> requestCaptor = ArgumentCaptor.forClass(BankHoldRequestDto.class);
        verify(bankHoldClient).requestHold(routingCaptor.capture(), requestCaptor.capture());
        assertEquals(ORDER_ID, routingCaptor.getValue().aggregateId());
        assertEquals(STUDENT_ID, routingCaptor.getValue().studentId());
        BankHoldRequestDto sent = requestCaptor.getValue();
        assertEquals(ORDER_REF.toString(), sent.orderId());
        assertEquals(STUDENT_ID, sent.studentId());
        assertEquals(COURSE_ID, sent.courseId());
        assertEquals(new BigDecimal("350.00"), sent.amount());
        assertEquals("DIRECT_PURCHASE", sent.orderType());
    }

    @Test
    @DisplayName("requestHold: a non-AI hold carries neither offer_id nor credits_quantity (B8)")
    void requestHold_nonAiHold_hasNoPurchaseReference() {
        OrderEntity order = orderAt(OrderStatus.CREATED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.requestHold(ORDER_ID);

        ArgumentCaptor<BankHoldRequestDto> requestCaptor = ArgumentCaptor.forClass(BankHoldRequestDto.class);
        verify(bankHoldClient).requestHold(any(SagaRouting.class), requestCaptor.capture());
        assertNull(requestCaptor.getValue().offerId());
        assertNull(requestCaptor.getValue().creditsQuantity());
    }

    @Test
    @DisplayName("requestHold: a store AI credits hold carries offer_id and credits_quantity from the persisted "
            + "AI credit order, not from the editable offer (B8)")
    void requestHold_storeAiCreditsHold_carriesPersistedPurchaseReference() {
        OrderEntity order = orderAt(OrderStatus.CREATED);
        order.setItemType(ItemType.AI_CREDITS);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(aiCreditOrderService.findByLlmOrderId(ORDER_REF))
                .thenReturn(Optional.of(aiCreditOrder("7", 500)));

        aiAwareService().requestHold(ORDER_ID);

        ArgumentCaptor<BankHoldRequestDto> requestCaptor = ArgumentCaptor.forClass(BankHoldRequestDto.class);
        verify(bankHoldClient).requestHold(any(SagaRouting.class), requestCaptor.capture());
        assertEquals("7", requestCaptor.getValue().offerId());
        assertEquals(500, requestCaptor.getValue().creditsQuantity());
        assertEquals("DIRECT_PURCHASE", requestCaptor.getValue().orderType());
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("requestHold: a chest AI credits prize hold carries the prize source offer and the drawn credits "
            + "persisted in the AI credit order (B8)")
    void requestHold_chestAiCreditsHold_carriesPrizeSourceOffer() {
        OrderEntity order = orderAt(OrderStatus.CREATED);
        order.setItemType(ItemType.AI_CREDITS);
        order.setOrderKind(OrderKind.CHEST);
        order.setOfferId(null);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(aiCreditOrderService.findByLlmOrderId(ORDER_REF))
                .thenReturn(Optional.of(aiCreditOrder("20", 1500)));

        aiAwareService().requestHold(ORDER_ID);

        ArgumentCaptor<BankHoldRequestDto> requestCaptor = ArgumentCaptor.forClass(BankHoldRequestDto.class);
        verify(bankHoldClient).requestHold(any(SagaRouting.class), requestCaptor.capture());
        assertEquals("20", requestCaptor.getValue().offerId());
        assertEquals(1500, requestCaptor.getValue().creditsQuantity());
    }

    @Test
    @DisplayName("requestHold: an AI credits order without its persisted AI credit order never requests a hold (B8)")
    void requestHold_aiCreditsWithoutReservation_failsClosed() {
        OrderEntity order = orderAt(OrderStatus.CREATED);
        order.setItemType(ItemType.AI_CREDITS);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(aiCreditOrderService.findByLlmOrderId(ORDER_REF)).thenReturn(Optional.empty());
        OrderHoldServiceImpl service = aiAwareService();

        assertThrows(IllegalStateException.class, () -> service.requestHold(ORDER_ID));

        verifyNoInteractions(bankHoldClient);
    }

    private OrderHoldServiceImpl aiAwareService() {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        OrderClosureEffects closure = new OrderClosureEffects(offerStockService, purchaseNoticeService);
        PurchaseRollbackService rollback = new PurchaseRollbackServiceImpl(orderRepository, bankHoldClient,
                transactionTemplate, closure, itemRevokeClient, offerRepository, reviewService, null);
        return new OrderHoldServiceImpl(orderRepository, bankHoldClient, transactionTemplate,
                closure, rollback, offerRepository, aiCreditOrderService);
    }

    private static AiCreditOrderEntity aiCreditOrder(String offerRef, int creditsQuantity) {
        return AiCreditOrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .llmOrderId(ORDER_REF)
                .offerRef(offerRef)
                .creditsQuantity(creditsQuantity)
                .build();
    }

    @Test
    @DisplayName("requestHold: lazily assigns orderRef UUID when null so Bank receives valid UUID")
    void requestHold_shouldAssignLazyOrderRef_whenOrderRefIsNull() {
        OrderEntity order = orderAt(OrderStatus.CREATED);
        order.setOrderRef(null);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.requestHold(ORDER_ID);

        assertNotNull(order.getOrderRef());
        verify(orderRepository).assignMissingOrderRef(ORDER_ID, order.getOrderRef());
        ArgumentCaptor<BankHoldRequestDto> requestCaptor = ArgumentCaptor.forClass(BankHoldRequestDto.class);
        verify(bankHoldClient).requestHold(any(SagaRouting.class), requestCaptor.capture());
        assertEquals(order.getOrderRef().toString(), requestCaptor.getValue().orderId());
        assertDoesNotThrow(() -> UUID.fromString(requestCaptor.getValue().orderId()));
    }

    @Test
    @DisplayName("requestHold: the outbox command is written strictly before the transaction commits")
    void requestHold_shouldWriteOutboxCommand_beforeTransactionCommits() {
        OrderEntity order = orderAt(OrderStatus.CREATED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.requestHold(ORDER_ID);

        InOrder inOrder = inOrder(transactionManager, bankHoldClient);
        inOrder.verify(transactionManager).getTransaction(any(TransactionDefinition.class));
        inOrder.verify(bankHoldClient).requestHold(any(SagaRouting.class), any(BankHoldRequestDto.class));
        inOrder.verify(transactionManager).commit(any(TransactionStatus.class));
    }

    // ---- 2.4: Granted -> HOLD_GRANTED + holdId persisted ----

    @Test
    @DisplayName("applyHoldResult: Granted sets holdId, stores the expiry in UTC and transitions to HOLD_GRANTED")
    void applyHoldResult_shouldSetHoldId_andTransitionToHoldGranted_whenGranted() {
        OrderEntity order = orderAt(OrderStatus.HOLD_REQUESTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        Instant expiresAt = Instant.parse("2026-10-05T15:00:00Z");

        orderHoldService.applyHoldResult(ORDER_ID, new BankHoldResultDto.Granted("evt-1", "hld-77", expiresAt));

        assertEquals(OrderStatus.HOLD_GRANTED, order.getStatus());
        assertEquals("hld-77", order.getHoldId());
        assertEquals(LocalDateTime.of(2026, 10, 5, 15, 0), order.getHoldExpiresAt());
    }

    @Test
    @DisplayName("applyHoldResult: Granted without an expiresAt persists a null holdExpiresAt")
    void applyHoldResult_shouldPersistNullHoldExpiresAt_whenGrantedWithoutExpiry() {
        OrderEntity order = orderAt(OrderStatus.HOLD_REQUESTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID, new BankHoldResultDto.Granted("evt-1", "hld-77", null));

        assertEquals(OrderStatus.HOLD_GRANTED, order.getStatus());
        assertEquals("hld-77", order.getHoldId());
        assertNull(order.getHoldExpiresAt());
    }

    // ---- 2.5: Rejected(INSUFFICIENT_FUNDS) -> REJECTED_INSUFFICIENT_FUNDS, no holdId ----

    @Test
    @DisplayName("applyHoldResult: Rejected with INSUFFICIENT_FUNDS transitions without persisting a holdId")
    void applyHoldResult_shouldTransitionToRejectedInsufficientFunds_whenInsufficientFunds() {
        OrderEntity order = orderAt(OrderStatus.HOLD_REQUESTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID,
                new BankHoldResultDto.Rejected("INSUFFICIENT_FUNDS", "no funds"));

        assertEquals(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, order.getStatus());
        assertNull(order.getHoldId());
        assertNull(order.getHoldExpiresAt());
    }

    // ---- 2.6: all 10 Accounting contract rejection reasons (DEC-009, US-5193 T07) ----

    @ParameterizedTest(name = "applyHoldResult: {0} -> status {1}, reason {2}")
    @CsvSource({
            "INSUFFICIENT_BALANCE, REJECTED_INSUFFICIENT_FUNDS, INSUFFICIENT_FUNDS",
            "ACCOUNT_NOT_FOUND, REJECTED, ACCOUNT_NOT_FOUND",
            "ACCOUNT_INACTIVE, REJECTED, ACCOUNT_INACTIVE",
            "HOLD_ALREADY_EXISTS, REJECTED, HOLD_ALREADY_EXISTS",
            "HOLD_NOT_FOUND, REJECTED, HOLD_NOT_FOUND",
            "INVALID_HOLD_STATE, REJECTED, INVALID_HOLD_STATE",
            "INVALID_AMOUNT, REJECTED, INVALID_AMOUNT",
            "INVALID_ORDER_TYPE, REJECTED, INVALID_ORDER_TYPE",
            "INVALID_TTL, REJECTED, INVALID_TTL",
            "MALFORMED_COMMAND, REJECTED, MALFORMED_COMMAND"
    })
    @DisplayName("applyHoldResult: records proper status and reason for all 10 contract rejection reasons (US-5193 T07)")
    void applyHoldResult_shouldRecordStatusAndReason_forContractRejections(
            String wireCode, OrderStatus expectedStatus, OrderRejectionReason expectedReason) {
        OrderEntity order = orderAt(OrderStatus.HOLD_REQUESTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID,
                new BankHoldResultDto.Rejected(wireCode, "rejection detail"));

        assertEquals(expectedStatus, order.getStatus());
        assertEquals(expectedReason, order.getRejectionReason());
        assertNull(order.getHoldId());
        assertNull(order.getHoldExpiresAt());
    }

    // ---- 2.7: unrecognized / null / blank reason falls back to PROVISION_FAILED, with a WARN log ----

    @Test
    @DisplayName("applyHoldResult: unknown reason falls back to REJECTED and logs a warning")
    void applyHoldResult_shouldFallBack_whenReasonUnrecognized(CapturedOutput output) {
        OrderEntity order = orderAt(OrderStatus.HOLD_REQUESTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID,
                new BankHoldResultDto.Rejected("SOME_FUTURE_CODE", "unrecognized"));

        assertEquals(OrderStatus.REJECTED, order.getStatus());
        assertEquals(OrderRejectionReason.PROVISION_FAILED, order.getRejectionReason());
        assertNull(order.getHoldId());
        assertTrue(output.getOut().contains("SOME_FUTURE_CODE") || output.getAll().contains("SOME_FUTURE_CODE"));
    }

    @Test
    @DisplayName("applyHoldResult: null/blank reason falls back to REJECTED and logs a warning")
    void applyHoldResult_shouldFallBack_whenReasonNullOrBlank(CapturedOutput output) {
        OrderEntity order = orderAt(OrderStatus.HOLD_REQUESTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID, new BankHoldResultDto.Rejected(null, null));

        assertEquals(OrderStatus.REJECTED, order.getStatus());
        assertEquals(OrderRejectionReason.PROVISION_FAILED, order.getRejectionReason());
        assertNull(order.getHoldId());
        assertTrue(output.getAll().toLowerCase(java.util.Locale.ROOT).contains("warn")
                || output.getAll().contains("reason"));
    }

    @Test
    @DisplayName("expireHold: transitions HOLD_REQUESTED -> EXPIRED directly")
    void expireHold_shouldTransitionToExpired() {
        OrderEntity order = orderAt(OrderStatus.HOLD_REQUESTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.expireHold(ORDER_ID);

        assertEquals(OrderStatus.EXPIRED, order.getStatus());
        assertNull(order.getHoldId());
        assertNull(order.getHoldExpiresAt());
    }

    // ---- 2.8: guarded, idempotent application ----

    @Test
    @DisplayName("applyHoldResult: a late rejection after EXPIRED is ignored, logged, does not throw or write")
    void applyHoldResult_shouldIgnoreLateResult_whenOrderAlreadyExpired() {
        OrderEntity order = orderAt(OrderStatus.EXPIRED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID, new BankHoldResultDto.Rejected("evt-1", "INSUFFICIENT_FUNDS"));

        assertEquals(OrderStatus.EXPIRED, order.getStatus());
        assertNull(order.getHoldId());
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("applyHoldResult: a duplicate result after HOLD_GRANTED is ignored, logged, does not throw")
    void applyHoldResult_shouldIgnoreDuplicateResult_whenOrderAlreadyGranted() {
        OrderEntity order = orderAt(OrderStatus.HOLD_GRANTED);
        order.setHoldId("hld-first");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID, new BankHoldResultDto.Granted("evt-1", "hld-second", Instant.now()));

        assertEquals(OrderStatus.HOLD_GRANTED, order.getStatus());
        assertEquals("hld-first", order.getHoldId());
        assertNull(order.getHoldExpiresAt());
    }

    @Test
    @DisplayName("applyHoldResult: late Granted on student-cancelled order requests release (US-9733 T06)")
    void applyHoldResult_shouldRecordHoldIdAndRequestRelease_whenStudentCancelled() {
        OrderEntity order = orderAtCancelled(OrderCancellationReason.CANCELLED_BY_STUDENT);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        Instant expiresAt = Instant.parse("2026-10-15T15:30:00Z");
        orderHoldService.applyHoldResult(ORDER_ID, new BankHoldResultDto.Granted("evt-1", "hld-late-99", expiresAt));

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals("hld-late-99", order.getHoldId());
        assertNotNull(order.getHoldExpiresAt());

        ArgumentCaptor<BankHoldReleaseRequestDto> releaseCaptor =
                ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        ArgumentCaptor<SagaRouting> routingCaptor = ArgumentCaptor.forClass(SagaRouting.class);
        verify(bankHoldClient).releaseHold(routingCaptor.capture(), releaseCaptor.capture());

        assertEquals(ORDER_ID, routingCaptor.getValue().aggregateId());
        assertEquals(STUDENT_ID, routingCaptor.getValue().studentId());
        assertEquals("hld-late-99", releaseCaptor.getValue().holdId());
        assertEquals(BankHoldReleaseReason.PURCHASE_NOT_COMPLETED, releaseCaptor.getValue().releaseReason());
    }

    @Test
    @DisplayName("applyHoldResult: duplicate late Granted on student-cancelled order deduplicated (US-9733 T06)")
    void applyHoldResult_shouldDeduplicateLateGranted_whenStudentCancelledAndHoldIdAlreadyRecorded() {
        OrderEntity order = orderAtCancelled(OrderCancellationReason.CANCELLED_BY_STUDENT);
        order.setHoldId("hld-already-recorded");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID,
                new BankHoldResultDto.Granted("evt-2", "hld-already-recorded", Instant.now()));

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals("hld-already-recorded", order.getHoldId());
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("applyHoldResult: late Rejected on student-cancelled order is ignored (US-9733 T06)")
    void applyHoldResult_shouldIgnoreLateRejected_whenStudentCancelled() {
        OrderEntity order = orderAtCancelled(OrderCancellationReason.CANCELLED_BY_STUDENT);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID, new BankHoldResultDto.Rejected("evt-3", "INSUFFICIENT_BALANCE"));

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertNull(order.getHoldId());
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("applyHoldResult: late Granted on order cancelled for other reason is ignored (US-9733 T06)")
    void applyHoldResult_shouldIgnoreLateGranted_whenCancelledForOtherReason() {
        OrderEntity order = orderAtCancelled(OrderCancellationReason.HOLD_NOT_SETTLED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID, new BankHoldResultDto.Granted("evt-4", "hld-other", Instant.now()));

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertNull(order.getHoldId());
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("applyHoldResult: late Granted on expired order requests release (US-10510)")
    void applyHoldResult_shouldRecordHoldIdAndRequestRelease_whenExpired() {
        OrderEntity order = orderAtExpired();
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        Instant expiresAt = Instant.parse("2026-10-15T15:30:00Z");
        orderHoldService.applyHoldResult(ORDER_ID, new BankHoldResultDto.Granted("evt-1", "hld-late-exp", expiresAt));

        assertEquals(OrderStatus.EXPIRED, order.getStatus());
        assertEquals("hld-late-exp", order.getHoldId());
        assertNotNull(order.getHoldExpiresAt());

        ArgumentCaptor<BankHoldReleaseRequestDto> releaseCaptor =
                ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        ArgumentCaptor<SagaRouting> routingCaptor = ArgumentCaptor.forClass(SagaRouting.class);
        verify(bankHoldClient).releaseHold(routingCaptor.capture(), releaseCaptor.capture());

        assertEquals(ORDER_ID, routingCaptor.getValue().aggregateId());
        assertEquals(STUDENT_ID, routingCaptor.getValue().studentId());
        assertEquals("hld-late-exp", releaseCaptor.getValue().holdId());
        assertEquals(BankHoldReleaseReason.PURCHASE_NOT_COMPLETED, releaseCaptor.getValue().releaseReason());
    }

    @Test
    @DisplayName("applyHoldResult: duplicate late Granted on expired order deduplicated (US-10510)")
    void applyHoldResult_shouldDeduplicateLateGranted_whenExpiredAndHoldIdAlreadyRecorded() {
        OrderEntity order = orderAtExpired();
        order.setHoldId("hld-already-recorded");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID,
                new BankHoldResultDto.Granted("evt-2", "hld-already-recorded", Instant.now()));

        assertEquals(OrderStatus.EXPIRED, order.getStatus());
        assertEquals("hld-already-recorded", order.getHoldId());
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("applyHoldResult: late Rejected on expired order is ignored (US-10510)")
    void applyHoldResult_shouldIgnoreLateRejected_whenExpired() {
        OrderEntity order = orderAtExpired();
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID, new BankHoldResultDto.Rejected("evt-3", "INSUFFICIENT_BALANCE"));

        assertEquals(OrderStatus.EXPIRED, order.getStatus());
        assertNull(order.getHoldId());
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("applyHoldResult: a missing order is ignored, logged, does not throw")
    void applyHoldResult_shouldIgnoreMissingOrder() {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.empty());

        orderHoldService.applyHoldResult(ORDER_ID, new BankHoldResultDto.Granted("evt-1", "hld-x", Instant.now()));

        verify(orderRepository, times(0)).save(any());
    }

    @Test
    @DisplayName("expireHold: a missing order is ignored, logged, does not throw")
    void expireHold_shouldIgnoreMissingOrder() {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.empty());

        orderHoldService.expireHold(ORDER_ID);

        verify(orderRepository, times(0)).save(any());
    }

    @Test
    @DisplayName("expireHold: an order not currently HOLD_REQUESTED is ignored, logged, does not throw")
    void expireHold_shouldIgnoreOrder_whenNotHoldRequested() {
        OrderEntity order = orderAt(OrderStatus.HOLD_GRANTED);
        order.setHoldId("hld-first");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.expireHold(ORDER_ID);

        assertEquals(OrderStatus.HOLD_GRANTED, order.getStatus());
        assertEquals("hld-first", order.getHoldId());
    }

    // ---- Phase 10 (US-138 T03 DoD closure): release on rejection/expiry ----

    @Test
    @DisplayName("applyHoldResult: Rejected on an order with a stockReservationId releases the offer's stock once, "
            + "after the transition (10.1)")
    void applyHoldResult_shouldReleaseStock_whenRejectedAndReservationExists() {
        OrderEntity order = orderAt(OrderStatus.HOLD_REQUESTED, "stk-rsv-abc");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID,
                new BankHoldResultDto.Rejected("INSUFFICIENT_FUNDS", "no funds"));

        assertEquals(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, order.getStatus());
        verify(offerStockService, times(1)).release(order.getOfferId());
    }

    @Test
    @DisplayName("applyHoldResult: Rejected with other reason on an order with reservation releases stock")
    void applyHoldResult_shouldReleaseStock_whenRejectedWithOtherReasonAndReservationExists() {
        OrderEntity order = orderAt(OrderStatus.HOLD_REQUESTED, "stk-rsv-def");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID,
                new BankHoldResultDto.Rejected("ACCOUNT_INACTIVE", "inactive"));

        assertEquals(OrderStatus.REJECTED, order.getStatus());
        assertEquals(OrderRejectionReason.ACCOUNT_INACTIVE, order.getRejectionReason());
        verify(offerStockService, times(1)).release(order.getOfferId());
        verify(purchaseNoticeService).noticeFailed(order);
    }

    @Test
    @DisplayName("applyHoldResult: Rejected on an order without a stockReservationId never calls release (10.2)")
    void applyHoldResult_shouldNotReleaseStock_whenRejectedAndNoReservation() {
        OrderEntity order = orderAt(OrderStatus.HOLD_REQUESTED, null);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldResult(ORDER_ID,
                new BankHoldResultDto.Rejected("INSUFFICIENT_FUNDS", "no funds"));

        assertEquals(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, order.getStatus());
        verify(offerStockService, never()).release(any());
    }

    @Test
    @DisplayName("expireHold: an order with a stockReservationId releases the offer's stock once, "
            + "after the transition (10.3)")
    void expireHold_shouldReleaseStock_whenReservationExists() {
        OrderEntity order = orderAt(OrderStatus.HOLD_REQUESTED, "stk-rsv-abc");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.expireHold(ORDER_ID);

        assertEquals(OrderStatus.EXPIRED, order.getStatus());
        verify(offerStockService, times(1)).release(order.getOfferId());
        verify(purchaseNoticeService).noticeFailed(order);
    }

    @Test
    @DisplayName("expireHold/applyHoldResult: the HD4 guard discarding the operation never calls release (10.4)")
    void guard_shouldNotReleaseStock_whenOperationIsDiscarded() {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.empty());

        orderHoldService.expireHold(ORDER_ID);
        orderHoldService.applyHoldResult(ORDER_ID, new BankHoldResultDto.Granted("evt-1", "hld-x", Instant.now()));

        verify(offerStockService, never()).release(any());
        verify(purchaseNoticeService, never()).noticeFailed(any());
    }

    // ---- Change 4: expireGrantedHold (new HOLD_GRANTED guard, proposal §1/§2) ----

    @Test
    @DisplayName("expireGrantedHold: transitions HOLD_GRANTED -> EXPIRED and releases stock when a reservation exists")
    void expireGrantedHold_shouldTransitionToExpired_andReleaseStock_whenGranted() {
        OrderEntity order = orderAt(OrderStatus.HOLD_GRANTED, "stk-rsv-granted");
        order.setHoldId("hld-granted-123");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.expireGrantedHold(ORDER_ID);

        assertEquals(OrderStatus.EXPIRED, order.getStatus());
        verify(offerStockService, times(1)).release(order.getOfferId());
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("expireGrantedHold: transitions HOLD_GRANTED -> EXPIRED with no release when there is no reservation")
    void expireGrantedHold_shouldTransitionToExpired_withNoRelease_whenNoReservation() {
        OrderEntity order = orderAt(OrderStatus.HOLD_GRANTED, null);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.expireGrantedHold(ORDER_ID);

        assertEquals(OrderStatus.EXPIRED, order.getStatus());
        verify(offerStockService, never()).release(any());
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("expireGrantedHold: a no-op when the order is at HOLD_REQUESTED")
    void expireGrantedHold_shouldNoOp_whenOrderIsAtHoldRequested() {
        OrderEntity order = orderAt(OrderStatus.HOLD_REQUESTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.expireGrantedHold(ORDER_ID);

        assertEquals(OrderStatus.HOLD_REQUESTED, order.getStatus());
        verify(offerStockService, never()).release(any());
    }

    @Test
    @DisplayName("expireGrantedHold: a no-op when the order is at ITEM_PROVISION_REQUESTED")
    void expireGrantedHold_shouldNoOp_whenOrderIsAtItemProvisionRequested() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISION_REQUESTED);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.expireGrantedHold(ORDER_ID);

        assertEquals(OrderStatus.ITEM_PROVISION_REQUESTED, order.getStatus());
        verify(offerStockService, never()).release(any());
    }

    @Test
    @DisplayName("expireGrantedHold: a no-op when the order is missing")
    void expireGrantedHold_shouldNoOp_whenOrderIsMissing() {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.empty());

        orderHoldService.expireGrantedHold(ORDER_ID);

        verify(offerStockService, never()).release(any());
    }

    @Test
    @DisplayName("expireHold: still ignores an order at HOLD_GRANTED (regression: the guard is untouched)")
    void expireHold_shouldStillIgnoreOrder_whenAtHoldGranted() {
        OrderEntity order = orderAt(OrderStatus.HOLD_GRANTED);
        order.setHoldId("hld-first");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.expireHold(ORDER_ID);

        assertEquals(OrderStatus.HOLD_GRANTED, order.getStatus());
        assertEquals("hld-first", order.getHoldId());
        verify(offerStockService, never()).release(any());
    }

    // ---- chest order that drew coins (DEC-034) ----

    private OrderEntity coinsChestOrderAt(OrderStatus status) {
        OrderEntity order = orderAt(status);
        order.setItemType(null);
        order.setOfferId(null);
        order.setOrderKind(OrderKind.CHEST);
        order.setChestId(5L);
        order.setHoldId("hld-coins");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        return order;
    }

    @Test
    @DisplayName("cancelReleasedHold: a coins chest order at ITEM_PROVISIONED is left to reconciliation, never revoked")
    void cancelReleasedHold_shouldNotCompensateACoinsChestOrder_norReadAnOffer() {
        OrderEntity order = coinsChestOrderAt(OrderStatus.ITEM_PROVISIONED);

        orderHoldService.cancelReleasedHold(ORDER_ID);

        assertEquals(OrderStatus.ITEM_PROVISIONED, order.getStatus());
        verifyNoInteractions(itemRevokeClient);
        verify(offerRepository, never()).findById(any());
    }

    @Test
    @DisplayName("applyHoldExpired: a coins chest order expires like a life, without any revoke")
    void applyHoldExpired_shouldExpireACoinsChestOrder_withoutRevoke() {
        coinsChestOrderAt(OrderStatus.HOLD_GRANTED);

        orderHoldService.applyHoldExpired(ORDER_ID);

        verifyNoInteractions(itemRevokeClient);
        verify(offerRepository, never()).findById(any());
    }

    // ---- cancelReleasedHold (Issue #114) ----

    @Test
    @DisplayName("cancelReleasedHold: transitions HOLD_GRANTED -> EXPIRED and releases stock when reservation exists")
    void cancelReleasedHold_shouldExpireOrder_andReleaseStock_whenHoldGrantedAndReservationExists() {
        OrderEntity order = orderAt(OrderStatus.HOLD_GRANTED, "stk-rsv-granted");
        order.setHoldId("hld-123");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.cancelReleasedHold(ORDER_ID);

        assertEquals(OrderStatus.EXPIRED, order.getStatus());
        assertNull(order.getCancellationReason());
        verify(offerStockService, times(1)).release(order.getOfferId());
    }

    @Test
    @DisplayName("cancelReleasedHold: transitions HOLD_GRANTED -> EXPIRED with no release when no reservation exists")
    void cancelReleasedHold_shouldExpireOrder_withNoRelease_whenHoldGrantedAndNoReservation() {
        OrderEntity order = orderAt(OrderStatus.HOLD_GRANTED, null);
        order.setHoldId("hld-123");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.cancelReleasedHold(ORDER_ID);

        assertEquals(OrderStatus.EXPIRED, order.getStatus());
        assertNull(order.getCancellationReason());
        verify(offerStockService, never()).release(any());
    }

    @Test
    @DisplayName("cancelReleasedHold: transitions ITEM_PROVISION_REQUESTED -> CANCELLED and releases stock")
    void cancelReleasedHold_shouldCancelOrder_andReleaseStock_whenItemProvisionRequested() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISION_REQUESTED, "stk-rsv-prov");
        order.setHoldId("hld-123");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.cancelReleasedHold(ORDER_ID);

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED, order.getCancellationReason());
        verify(offerStockService, times(1)).release(order.getOfferId());
        verify(itemRevokeClient).requestRevoke(any(), any());
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("cancelReleasedHold: fully rolls back an active credited item")
    void cancelReleasedHold_shouldCancelOrder_whenItemProvisioned() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED, null);
        order.setHoldId("hld-123");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.cancelReleasedHold(ORDER_ID);

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED, order.getCancellationReason());
        verify(offerStockService, never()).release(any());
    }

    @Test
    void cancelReleasedHold_shouldPreserveLifeProvisionedBehavior() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED, null);
        order.setItemType(ItemType.LIFE);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.cancelReleasedHold(ORDER_ID);

        assertEquals(OrderStatus.ITEM_PROVISIONED, order.getStatus());
        verify(offerStockService, never()).release(any());
    }

    @Test
    void cancelReleasedHold_shouldPreserveLegacyLife_withoutSnapshot() {
        OrderEntity order = orderAt(OrderStatus.ITEM_PROVISIONED, null);
        order.setItemType(null);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(offerRepository.findById(order.getOfferId())).thenReturn(Optional.of(
                CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).itemType(ItemType.LIFE).build()));

        orderHoldService.cancelReleasedHold(ORDER_ID);

        assertEquals(OrderStatus.ITEM_PROVISIONED, order.getStatus());
        verify(itemRevokeClient, never()).requestRevoke(any(), any());
    }

    @ParameterizedTest
    @CsvSource({"ITEM_PROVISION_REQUESTED", "ITEM_PROVISIONED"})
    void applyHoldExpired_shouldCompensateActiveItem_withoutAnotherHoldRelease(OrderStatus status) {
        OrderEntity order = orderAt(status, "reserved-item");
        order.setHoldId("hld-123");
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.applyHoldExpired(ORDER_ID);

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED, order.getCancellationReason());
        verify(offerStockService).release(order.getOfferId());
        verify(itemRevokeClient).requestRevoke(any(), any());
        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("cancelReleasedHold: no-op when order is missing")
    void cancelReleasedHold_shouldNoOp_whenOrderIsMissing() {
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.empty());

        orderHoldService.cancelReleasedHold(ORDER_ID);

        verify(offerStockService, never()).release(any());
    }

    @Test
    @DisplayName("cancelReleasedHold: no-op when order is already at terminal CONFIRMED state")
    void cancelReleasedHold_shouldNoOp_whenOrderIsAlreadyConfirmed() {
        OrderEntity order = orderAt(OrderStatus.CONFIRMED, null);
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        orderHoldService.cancelReleasedHold(ORDER_ID);

        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        verify(offerStockService, never()).release(any());
    }

    @Nested
    @DisplayName("Synchronous transport tests (HTTP and mock)")
    class SynchronousTransportTests {

        private OrderHoldSyncClient syncClient;
        private OrderItemProvisionService provisionService;

        private OrderProvisionTrigger provisionTrigger;
        private OrderHoldServiceImpl syncService;

        @BeforeEach
        void setUpSyncService() {
            syncClient = mock(OrderHoldSyncClient.class);
            provisionService = mock(OrderItemProvisionService.class);
            provisionTrigger = mock(OrderProvisionTrigger.class);
            OrderHoldIdempotencyKeyGenerator keyGenerator = new OrderHoldIdempotencyKeyGenerator();

            @SuppressWarnings("unchecked")
            ObjectProvider<OrderHoldSyncClient> provider = mock(ObjectProvider.class);
            org.mockito.Mockito.lenient().when(provider.getIfAvailable()).thenReturn(syncClient);

            OrderHoldSyncSupport syncSupport = new OrderHoldSyncSupport(provider, keyGenerator);
            TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
            OrderClosureEffects closure = new OrderClosureEffects(offerStockService, purchaseNoticeService);
            PurchaseRollbackService rollback = new PurchaseRollbackServiceImpl(orderRepository, bankHoldClient,
                    transactionTemplate, closure, itemRevokeClient, offerRepository, reviewService, null);

            OrderHoldSettings settings = new OrderHoldSettings(closure, rollback, offerRepository,
                    aiCreditOrderService, syncSupport, provisionService, provisionTrigger);
            syncService = new OrderHoldServiceImpl(orderRepository, bankHoldClient, transactionTemplate, settings);
        }

        @Test
        @DisplayName("requestHold: Granted transitions to HOLD_GRANTED, hands provisioning to the async trigger, never writes outbox")
        void requestHold_sync_granted_transitionsToHoldGranted_triggersProvisioning_andNeverWritesOutbox() {
            OrderEntity order = orderAt(OrderStatus.CREATED);
            when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
            UUID holdUuid = UUID.randomUUID();
            Instant expiresAt = Instant.now().plusSeconds(300);
            when(syncClient.createHold(any(OrderHoldCreateRequest.class)))
                    .thenReturn(new OrderHoldResult.Granted(holdUuid, expiresAt, order.getAppliedPrice()));

            syncService.requestHold(ORDER_ID);

            assertEquals(OrderStatus.HOLD_GRANTED, order.getStatus());
            assertEquals(holdUuid.toString(), order.getHoldId());
            verify(provisionTrigger).requestProvision(ORDER_ID);
            verify(provisionService, never()).requestProvision(any());
            verify(bankHoldClient, never()).requestHold(any(), any());
        }

        @Test
        @DisplayName("requestHold: INSUFFICIENT_BALANCE transitions to REJECTED_INSUFFICIENT_FUNDS, releases stock, and never writes outbox")
        void requestHold_sync_rejected_insufficientBalance_transitionsToRejectedInsufficientFunds_andNeverWritesOutbox() {
            OrderEntity order = orderAt(OrderStatus.CREATED, "stock-res-1");
            when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
            when(syncClient.createHold(any(OrderHoldCreateRequest.class)))
                    .thenReturn(new OrderHoldResult.Rejected("INSUFFICIENT_BALANCE", "No hay saldo suficiente"));

            syncService.requestHold(ORDER_ID);

            assertEquals(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, order.getStatus());
            verify(offerStockService).release(order.getOfferId());
            verify(purchaseNoticeService).noticeFailed(order);
            verify(provisionService, never()).requestProvision(any());
            verify(provisionTrigger, never()).requestProvision(any());
            verify(bankHoldClient, never()).requestHold(any(), any());
        }

        @Test
        @DisplayName("requestHold: other rejection transitions to REJECTED with cause, releases stock, and never writes outbox")
        void requestHold_sync_rejected_otherReason_transitionsToRejected_andNeverWritesOutbox() {
            OrderEntity order = orderAt(OrderStatus.CREATED, "stock-res-1");
            when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
            when(syncClient.createHold(any(OrderHoldCreateRequest.class)))
                    .thenReturn(new OrderHoldResult.Rejected("ACCOUNT_INACTIVE", "Cuenta inactiva"));

            syncService.requestHold(ORDER_ID);

            assertEquals(OrderStatus.REJECTED, order.getStatus());
            assertEquals(OrderRejectionReason.ACCOUNT_INACTIVE, order.getRejectionReason());
            verify(offerStockService).release(order.getOfferId());
            verify(purchaseNoticeService).noticeFailed(order);
            verify(provisionService, never()).requestProvision(any());
            verify(provisionTrigger, never()).requestProvision(any());
            verify(bankHoldClient, never()).requestHold(any(), any());
        }

        @Test
        @DisplayName("requestHold: Unknown leaves order in HOLD_REQUESTED, logs warning, and never writes outbox")
        void requestHold_sync_unknown_leavesOrderInHoldRequested_andNeverWritesOutbox(CapturedOutput output) {
            OrderEntity order = orderAt(OrderStatus.CREATED);
            when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
            when(syncClient.createHold(any(OrderHoldCreateRequest.class)))
                    .thenReturn(new OrderHoldResult.Unknown("504 Gateway Timeout"));

            syncService.requestHold(ORDER_ID);

            assertEquals(OrderStatus.HOLD_REQUESTED, order.getStatus());
            verify(provisionService, never()).requestProvision(any());
            verify(provisionTrigger, never()).requestProvision(any());
            verify(offerStockService, never()).release(any());
            verify(bankHoldClient, never()).requestHold(any(), any());
            assertTrue(output.getOut().contains("Order hold creation resulted in UNKNOWN outcome for orderId=42"));
        }

        @Test
        @DisplayName("requestHold: late grant on student cancelled order records hold and requests release")
        void requestHold_sync_lateGrant_onStudentCancelled_releasesHold() {
            OrderEntity order = orderAt(OrderStatus.CREATED);
            when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
            UUID holdUuid = UUID.randomUUID();
            Instant expiresAt = Instant.now().plusSeconds(300);
            when(syncClient.createHold(any(OrderHoldCreateRequest.class))).thenAnswer(invocation -> {
                order.cancel(OrderCancellationReason.CANCELLED_BY_STUDENT);
                return new OrderHoldResult.Granted(holdUuid, expiresAt, order.getAppliedPrice());
            });

            syncService.requestHold(ORDER_ID);

            assertEquals(OrderStatus.CANCELLED, order.getStatus());
            assertEquals(holdUuid.toString(), order.getHoldId());
            verify(bankHoldClient).releaseHold(any(SagaRouting.class), any(BankHoldReleaseRequestDto.class));
            verify(bankHoldClient, never()).requestHold(any(), any());
        }

        @Test
        @DisplayName("requestHold: late grant on expired order records hold and requests release")
        void requestHold_sync_lateGrant_onExpired_releasesHold() {
            OrderEntity order = orderAt(OrderStatus.CREATED);
            when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
            UUID holdUuid = UUID.randomUUID();
            Instant expiresAt = Instant.now().plusSeconds(300);
            when(syncClient.createHold(any(OrderHoldCreateRequest.class))).thenAnswer(invocation -> {
                order.transitionTo(OrderStatus.EXPIRED);
                return new OrderHoldResult.Granted(holdUuid, expiresAt, order.getAppliedPrice());
            });

            syncService.requestHold(ORDER_ID);

            assertEquals(OrderStatus.EXPIRED, order.getStatus());
            assertEquals(holdUuid.toString(), order.getHoldId());
            verify(bankHoldClient).releaseHold(any(SagaRouting.class), any(BankHoldReleaseRequestDto.class));
            verify(bankHoldClient, never()).requestHold(any(), any());
        }

        @Test
        @DisplayName("requestHold: Kafka transport writes HOLD_CREATE_REQUESTED to outbox via bankHoldClient")
        void requestHold_kafka_writesHoldCreateRequestedOutboxRow() {
            OrderEntity order = orderAt(OrderStatus.CREATED);
            when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

            orderHoldService.requestHold(ORDER_ID);

            assertEquals(OrderStatus.HOLD_REQUESTED, order.getStatus());
            verify(bankHoldClient).requestHold(any(SagaRouting.class), any(BankHoldRequestDto.class));
        }
    }
}
