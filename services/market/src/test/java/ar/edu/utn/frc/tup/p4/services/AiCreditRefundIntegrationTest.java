package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.impl.MockPurchaseRefundClient;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.PurchaseRefundedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingPurchaseRefundEventHandler;
import ar.edu.utn.frc.tup.p4.models.AiCreditClosureEvidence;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditSourceType;
import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * tpi-market#375 end to end on H2 with the mock transport: the refund command
 * is written to the outbox with the order's {@code REQUESTED} state, and
 * {@link MockPurchaseRefundClient} plays Accounting's answer after commit.
 */
@SpringBootTest(properties = "market.ai-credits.refund.enabled=true")
@DisplayName("tpi-market#375: AI credits refund, end to end with the mock transport")
class AiCreditRefundIntegrationTest {

    private static final String COURSE = "course-refund-it";
    private static final AiCreditClosureEvidence EVIDENCE =
            new AiCreditClosureEvidence("CLOSED_UNDELIVERED", LocalDateTime.parse("2026-11-06T12:00:00"));

    @Autowired
    private AiCreditRefundService refundService;

    @Autowired
    private AiCreditOrderRepository orders;

    @Autowired
    private OutboxEventRepository outbox;

    @Autowired
    private AccountingPurchaseRefundEventHandler handler;

    private AiCreditOrderEntity chargedOrder(String studentId) {
        UUID llmOrderId = UUID.randomUUID();
        return orders.save(AiCreditOrderEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE)
                .studentId(studentId)
                .llmOrderId(llmOrderId)
                .sourceType(AiCreditSourceType.ORDER)
                .sourceId("77")
                .offerRef("42")
                .creditsQuantity(50)
                .reservationId(UUID.randomUUID())
                .reservationStatus(AiCreditReservationStatus.RESERVED)
                .deliveryStatus(AiCreditDeliveryStatus.FAILED)
                .refundStatus(AiCreditRefundStatus.CLOSURE_REQUIRED)
                .holdId(UUID.randomUUID().toString())
                .holdOrderId(llmOrderId.toString())
                .chargedAmount(new BigDecimal("250.00"))
                .attempts(5)
                .build());
    }

    private List<OutboxEventEntity> commandsOf(AiCreditOrderEntity order) {
        return outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AI_CREDIT_ORDER.equals(row.getAggregateType()))
                .filter(row -> order.getId().equals(row.getAggregateId()))
                .toList();
    }

    private AiCreditOrderEntity reload(AiCreditOrderEntity order) {
        return orders.findById(order.getId()).orElseThrow();
    }

    @Test
    @DisplayName("refunded: command in the outbox, then PURCHASE_REFUNDED marks the order REFUNDED")
    void refundIsRequestedAndAnswered() {
        AiCreditOrderEntity order = chargedOrder(UUID.randomUUID().toString());

        assertThat(refundService.requestRefund(order.getLlmOrderId(), EVIDENCE))
                .isEqualTo(AiCreditRefundOutcome.REQUESTED);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(reload(order).getRefundStatus()).isEqualTo(AiCreditRefundStatus.REFUNDED));
        AiCreditOrderEntity refunded = reload(order);
        assertThat(refunded.getRefundReversalEntryId()).isNotBlank();
        assertThat(refunded.getRefundOriginalEntryId()).isNotBlank();
        assertThat(refunded.getRefundResolvedAt()).isNotNull();
        assertThat(refunded.getLlmOrderStatus()).isEqualTo("CLOSED_UNDELIVERED");
        List<OutboxEventEntity> rows = commandsOf(order);
        assertThat(rows).hasSize(1);
        OutboxEventEntity row = rows.get(0);
        assertThat(row.getId()).isEqualTo(refunded.getRefundEventId());
        assertThat(row.getEventType()).isEqualTo("PURCHASE_REFUND_REQUESTED");
        assertThat(row.getTopic()).isEqualTo("accounting.events");
        assertThat(row.getMessageKey()).isEqualTo(order.getStudentId() + ":" + COURSE);
        assertThat(row.getOrganizationId()).isEqualTo(TestOrganizations.ORG_A);
        assertThat(row.getPayload()).contains("\"order_id\":\"" + order.getHoldOrderId() + "\"")
                .contains("\"hold_id\":\"" + order.getHoldId() + "\"")
                .contains("\"llm_order_status\":\"CLOSED_UNDELIVERED\"")
                .contains("\"reason\":\"AI_CREDITS_NOT_DELIVERED\"");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(outbox.findById(row.getId()).orElseThrow().isProcessed()).isTrue());
    }

    @Test
    @DisplayName("a second request of a refunded order writes nothing")
    void refundedOrder_isNotRequestedTwice() {
        AiCreditOrderEntity order = chargedOrder(UUID.randomUUID().toString());
        refundService.requestRefund(order.getLlmOrderId(), EVIDENCE);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(reload(order).getRefundStatus()).isEqualTo(AiCreditRefundStatus.REFUNDED));

        assertThat(refundService.requestRefund(order.getLlmOrderId(), EVIDENCE))
                .isEqualTo(AiCreditRefundOutcome.ALREADY_REFUNDED);
        assertThat(commandsOf(order)).hasSize(1);
    }

    @Test
    @DisplayName("rejected: PURCHASE_REFUND_REJECTED leaves the order REJECTED with its reason")
    void refundIsRejected() {
        AiCreditOrderEntity order = chargedOrder(MockPurchaseRefundClient.REFUND_REJECTED_STUDENT_ID);

        refundService.requestRefund(order.getLlmOrderId(), EVIDENCE);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(reload(order).getRefundStatus()).isEqualTo(AiCreditRefundStatus.REJECTED));
        assertThat(reload(order).getRefundRejectionReason())
                .isEqualTo(MockPurchaseRefundClient.SIMULATED_REJECTION_REASON);
    }

    @Test
    @DisplayName("unanswered: the request is resent with a new event id after the reply timeout")
    void unansweredRequest_isResent() {
        AiCreditOrderEntity order = chargedOrder(MockPurchaseRefundClient.REFUND_TIMEOUT_STUDENT_ID);
        refundService.requestRefund(order.getLlmOrderId(), EVIDENCE);
        AiCreditOrderEntity requested = reload(order);
        UUID firstEventId = requested.getRefundEventId();
        assertThat(requested.getRefundStatus()).isEqualTo(AiCreditRefundStatus.REQUESTED);
        requested.setRefundRequestedAt(LocalDateTime.now().minusHours(2));
        orders.save(requested);

        assertThat(refundService.resendUnanswered()).isGreaterThanOrEqualTo(1);

        AiCreditOrderEntity resent = reload(order);
        assertThat(resent.getRefundStatus()).isEqualTo(AiCreditRefundStatus.REQUESTED);
        assertThat(resent.getRefundEventId()).isNotEqualTo(firstEventId);
        assertThat(commandsOf(order)).extracting(OutboxEventEntity::getId)
                .containsExactlyInAnyOrder(firstEventId, resent.getRefundEventId());
    }

    @Test
    @DisplayName("an answer to an older event id still refunds the order (Accounting refunds once)")
    void answerToOlderEventId_isApplied() {
        AiCreditOrderEntity order = chargedOrder(MockPurchaseRefundClient.REFUND_TIMEOUT_STUDENT_ID);
        refundService.requestRefund(order.getLlmOrderId(), EVIDENCE);
        AiCreditOrderEntity requested = reload(order);

        handler.handleRefunded(EventEnvelope.of("PURCHASE_REFUNDED", "accounting-service",
                new PurchaseRefundedPayloadDto(UUID.randomUUID().toString(), requested.getHoldOrderId(),
                        requested.getHoldId(), requested.getStudentId(), COURSE, new BigDecimal("250.00"),
                        UUID.randomUUID().toString(), UUID.randomUUID().toString()))
                .withOrganization(TestOrganizations.ORG_A));

        assertThat(reload(order).getRefundStatus()).isEqualTo(AiCreditRefundStatus.REFUNDED);
    }

    @Test
    @DisplayName("a redelivered answer is applied once")
    void redeliveredAnswer_isAppliedOnce() {
        AiCreditOrderEntity order = chargedOrder(MockPurchaseRefundClient.REFUND_TIMEOUT_STUDENT_ID);
        refundService.requestRefund(order.getLlmOrderId(), EVIDENCE);
        AiCreditOrderEntity requested = reload(order);
        EventEnvelope<PurchaseRefundRejectedPayloadDto> rejection = EventEnvelope.of("PURCHASE_REFUND_REJECTED",
                "accounting-service", new PurchaseRefundRejectedPayloadDto(requested.getRefundEventId().toString(),
                        requested.getHoldOrderId(), requested.getHoldId(), "HOLD_NOT_COMMITTED"))
                .withOrganization(TestOrganizations.ORG_A);

        handler.handleRejected(rejection);
        AiCreditOrderEntity firstApplied = reload(order);
        handler.handleRejected(rejection);

        AiCreditOrderEntity afterReplay = reload(order);
        assertThat(afterReplay.getRefundStatus()).isEqualTo(AiCreditRefundStatus.REJECTED);
        assertThat(afterReplay.getRefundRejectionReason()).isEqualTo("HOLD_NOT_COMMITTED");
        assertThat(afterReplay.getVersion()).isEqualTo(firstApplied.getVersion());
    }

    @Test
    @DisplayName("an order without a recorded charge is not refunded and stays for review")
    void missingCharge_isNotRequested() {
        AiCreditOrderEntity order = chargedOrder(UUID.randomUUID().toString());
        order.setChargedAmount(null);
        orders.save(order);

        assertThat(refundService.requestRefund(order.getLlmOrderId(), EVIDENCE))
                .isEqualTo(AiCreditRefundOutcome.MISSING_CHARGE);
        assertThat(commandsOf(order)).isEmpty();
        assertThat(reload(order).getRefundStatus()).isEqualTo(AiCreditRefundStatus.CLOSURE_REQUIRED);
    }
}
