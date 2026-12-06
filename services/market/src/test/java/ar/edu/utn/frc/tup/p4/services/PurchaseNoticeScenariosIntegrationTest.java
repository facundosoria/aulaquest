package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.impl.MockAccountingEquipSummaryClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.LifeCapReachedException;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.time.Instant;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.services.PurchaseNoticeContract.assertFailedNotice;
import static ar.edu.utn.frc.tup.p4.services.PurchaseNoticeContract.noticeRowsOf;
import static ar.edu.utn.frc.tup.p4.services.PurchaseNoticeContract.singleNotice;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * End-to-end tests for US-1051 T04 on the {@code mock} transport (the test
 * version of the platform bus, which logs each notice and marks it
 * delivered) with saga C delivery ({@code ITEM_CONFIRMED} answered by the
 * mock's {@code ITEM_CREDITED}, US-7697 T01). Each purchase goes through
 * {@link PurchaseOrderService#createOrder} against the Accounting mock, and
 * the outbox must hold exactly one notice per outcome, with the contract's
 * type, reason and payload. A failed item delivery is driven through the
 * {@code failProvision} seam until {@code ITEM_CREDIT_FAILED} exists (T05).
 */
@SpringBootTest
@DisplayName("US-1051 T04: purchase notices end to end on the mock transport")
class PurchaseNoticeScenariosIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration AWAIT_POLL_INTERVAL = Duration.ofMillis(50);

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @MockitoBean
    private GatewayCourseLifeParametersClient courseLifeParametersClient;

    @MockitoBean
    private BankHoldQueryClient bankHoldQueryClient;

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private AccountingHoldEventHandler accountingHoldEventHandler;

    @Autowired
    private OrderItemProvisionService orderItemProvisionService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PurchaseNoticeService purchaseNoticeService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
        when(courseLifeParametersClient.getMaxLives(anyString())).thenReturn(3);
    }

    private Long persistOffer(ItemType itemType, Integer livesGranted) {
        return offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-notice")
                .itemType(itemType)
                .customName("Escudo anti-error")
                .coinPrice(120)
                .livesGranted(livesGranted)
                .active(true)
                .deleted(false)
                .build()).getId();
    }

    private Long buy(String studentId, Long offerId) {
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-notice-" + UUID.randomUUID())
                .build();
        return Long.valueOf(purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, studentId, request).getOrderId());
    }

    private Long buyShield(String studentId) {
        return buy(studentId, persistOffer(ItemType.SHIELD, null));
    }

    private OrderEntity awaitStatus(Long orderId, OrderStatus status) {
        await().atMost(AWAIT_TIMEOUT).pollInterval(AWAIT_POLL_INTERVAL)
                .until(() -> orderRepository.findById(orderId).orElseThrow().getStatus() == status);
        return orderRepository.findById(orderId).orElseThrow();
    }

    private static String newStudent() {
        return "student-" + UUID.randomUUID().toString().substring(9);
    }

    @Test
    @DisplayName("Confirmed purchase: one PURCHASE_CONFIRMED with the applied price and the snapshot")
    void confirmedPurchase_shouldLeaveOnePurchaseConfirmed() throws Exception {
        OrderEntity order = awaitStatus(buyShield(newStudent()), OrderStatus.CONFIRMED);

        JsonNode payload = singleNotice(outboxEventRepository, objectMapper, order, "PURCHASE_CONFIRMED");
        assertThat(payload.get("amount").asInt()).isEqualTo(120);
        assertThat(payload.get("hold_id").asText()).isEqualTo(order.getHoldId());
        assertThat(payload.get("offer_name").asText()).isEqualTo("Escudo anti-error");
    }

    @Test
    @DisplayName("Confirmed life purchase: quantity is the number of lives the offer grants")
    void confirmedLifePurchase_shouldCarryLivesAsQuantity() throws Exception {
        OrderEntity order = awaitStatus(buy(newStudent(), persistOffer(ItemType.LIFE, 2)), OrderStatus.CONFIRMED);

        JsonNode payload = singleNotice(outboxEventRepository, objectMapper, order, "PURCHASE_CONFIRMED");
        assertThat(payload.get("item_type").asText()).isEqualTo("LIFE");
        assertThat(payload.get("quantity").asInt()).isEqualTo(2);
    }

    @Test
    @DisplayName("Insufficient funds: one PURCHASE_FAILED(INSUFFICIENT_FUNDS)")
    void insufficientFunds_shouldLeaveOnePurchaseFailed() throws Exception {
        OrderEntity order = awaitStatus(buyShield(MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID),
                OrderStatus.REJECTED_INSUFFICIENT_FUNDS);

        assertFailedNotice(outboxEventRepository, objectMapper, order, "INSUFFICIENT_FUNDS");
    }

    @Test
    @DisplayName("Accounting code without a notice reason of its own: one PURCHASE_FAILED(PROCESSING_ERROR)")
    void unknownAccountingCode_shouldLeaveOneProcessingError() throws Exception {
        OrderEntity order = awaitStatus(buyShield(MockBankHoldClient.UNKNOWN_REJECTION_STUDENT_ID),
                OrderStatus.REJECTED);

        assertFailedNotice(outboxEventRepository, objectMapper, order, "PROCESSING_ERROR");
    }

    @Test
    @DisplayName("Account not found: one PURCHASE_FAILED(ACCOUNT_UNAVAILABLE)")
    void accountNotFound_shouldLeaveOneAccountUnavailable() throws Exception {
        OrderEntity order = awaitStatus(buyShield(MockAccountingEquipSummaryClient.NO_ACCOUNT_STUDENT_ID),
                OrderStatus.REJECTED);

        assertFailedNotice(outboxEventRepository, objectMapper, order, "ACCOUNT_UNAVAILABLE");
    }

    @Test
    @DisplayName("Accounting rejects the hold for the life cap: one PURCHASE_FAILED(LIFE_CAP_REACHED)")
    void lifeCapAtHold_shouldLeaveOneLifeCapReached() throws Exception {
        OrderEntity order = orderRepository.save(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .orderRef(UUID.randomUUID()).courseId(COURSE_ID).studentId(newStudent()).offerId(7L)
                .itemType(ItemType.LIFE).offerName("Pack de vidas").quantity(1)
                .appliedPrice(new BigDecimal("120.00")).status(OrderStatus.HOLD_REQUESTED)
                .idempotencyKey(UUID.randomUUID().toString()).build());
        UUID commandId = UUID.randomUUID();
        outboxEventRepository.save(OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(commandId).aggregateType(OutboxEventEntity.AGGREGATE_ORDER).aggregateId(order.getId())
                .topic("accounting.events").eventType("HOLD_CREATE_REQUESTED").payload("{}")
                .createdAt(Instant.now()).processed(true).build());

        accountingHoldEventHandler.handle(EventEnvelope.of("HOLD_REJECTED", "accounting-service",
                new HoldEventDto(commandId.toString(), null, null, "MAX_LIVES_REACHED", "cap", null))
                .withOrganization(TestOrganizations.ORG_A));

        assertFailedNotice(outboxEventRepository, objectMapper, awaitStatus(order.getId(), OrderStatus.REJECTED),
                "LIFE_CAP_REACHED");
    }

    @Test
    @DisplayName("Life cap checked by Mercado before the hold: no order and no notice")
    void lifeCapBeforeHold_shouldLeaveNoNotice() {
        Long offerId = persistOffer(ItemType.LIFE, 1);
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId).idempotencyKey("idemp-notice-" + UUID.randomUUID()).build();

        assertThatThrownBy(() -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID,
                MockAccountingEquipSummaryClient.AT_LIFE_CAP_STUDENT_ID, request))
                .isInstanceOf(LifeCapReachedException.class);
        assertThat(orderRepository.findAll()).noneMatch(order ->
                MockAccountingEquipSummaryClient.AT_LIFE_CAP_STUDENT_ID.equals(order.getStudentId()));
    }

    @Test
    @DisplayName("Failed item delivery: one PURCHASE_FAILED(ITEM_DELIVERY_FAILED)")
    void failedDelivery_shouldLeaveOneItemDeliveryFailed() throws Exception {
        OrderEntity order = orderRepository.save(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .orderRef(UUID.randomUUID()).courseId(COURSE_ID).studentId(newStudent()).offerId(7L)
                .itemType(ItemType.SHIELD).offerName("Escudo anti-error").quantity(1)
                .appliedPrice(new BigDecimal("120.00")).holdId("hld-" + UUID.randomUUID())
                .status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .idempotencyKey(UUID.randomUUID().toString()).build());

        orderItemProvisionService.failProvision(order.getId(), "ITEM_PROVISION_FAILED");

        assertFailedNotice(outboxEventRepository, objectMapper, awaitStatus(order.getId(), OrderStatus.CANCELLED),
                "ITEM_DELIVERY_FAILED");
    }

    @Test
    @DisplayName("Expired reservation: one PURCHASE_FAILED(RESERVATION_EXPIRED)")
    void expiredReservation_shouldLeaveOneReservationExpired() throws Exception {
        OrderEntity order = awaitStatus(buyShield(MockBankHoldClient.BANK_TIMEOUT_STUDENT_ID), OrderStatus.EXPIRED);

        assertFailedNotice(outboxEventRepository, objectMapper, order, "RESERVATION_EXPIRED");
    }

    @Test
    @DisplayName("Rejected confirm with matched RELEASED hold: full rollback and one RESERVATION_EXPIRED notice")
    void rejectedConfirm_shouldCompensateAndLeaveReservationExpiredNotice() throws Exception {
        when(bankHoldQueryClient.getHoldStatus(anyString(), any())).thenAnswer(invocation -> {
            String holdId = invocation.getArgument(0);
            OrderEntity order = orderRepository.findByHoldId(holdId).orElseThrow();
            return new BankHoldStatusResponseDto(holdId, order.bankOrderId(), "DIRECT_PURCHASE",
                    order.getAppliedPrice(), BankHoldStatus.RELEASED, Instant.now(), "TTL_EXPIRED");
        });

        OrderEntity order = awaitStatus(buyShield(MockBankHoldClient.CONFIRM_FAILED_STUDENT_ID),
                OrderStatus.CANCELLED);

        assertThat(order.getCancellationReason()).isEqualTo(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        assertFailedNotice(outboxEventRepository, objectMapper, order, "RESERVATION_EXPIRED");
        assertThat(outboxEventRepository.findByAggregateIdAndEventType(order.getId(), "ITEM_REVOKE_REQUESTED"))
                .hasSize(1);
        assertThat(outboxEventRepository.findByAggregateIdAndEventType(order.getId(), "HOLD_RELEASE_REQUESTED"))
                .hasSize(1);
    }

    @Test
    @DisplayName("Historical HOLD_NOT_SETTLED cancellation retains its legacy no-notice policy")
    void historicalHoldNotSettled_shouldLeaveNoNotice() {
        OrderEntity historical = orderRepository.save(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .orderRef(UUID.randomUUID()).courseId(COURSE_ID).studentId(newStudent()).offerId(7L)
                .itemType(ItemType.SHIELD).offerName("Historical shield").quantity(1)
                .appliedPrice(new BigDecimal("120.00")).status(OrderStatus.CANCELLED)
                .cancellationReason(OrderCancellationReason.HOLD_NOT_SETTLED)
                .idempotencyKey(UUID.randomUUID().toString()).build());

        new TransactionTemplate(transactionManager).executeWithoutResult(
                transaction -> purchaseNoticeService.noticeFailed(historical));

        assertThat(orderRepository.findById(historical.getId()).orElseThrow().getCancellationReason())
                .isEqualTo(OrderCancellationReason.HOLD_NOT_SETTLED);
        assertThat(noticeRowsOf(outboxEventRepository, historical.getId())).isEmpty();
        assertThat(outboxEventRepository.findByAggregateIdAndEventType(historical.getId(), "ITEM_REVOKE_REQUESTED"))
                .isEmpty();
    }
}
