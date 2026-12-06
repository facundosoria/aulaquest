package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.boot.test.context.SpringBootTest;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.KafkaException;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Integration test for US-1051 T02 on the {@code kafka} transport with the
 * broker down: the {@link KafkaTemplate} is replaced by one whose sends
 * always fail, and no listener starts. Each final state of the purchase
 * writes its notice to the outbox in the same transaction that closes the
 * order, a rollback leaves neither, and a failed relay send leaves the
 * order closed and the notice pending for the next tick.
 */
@SpringBootTest(properties = {
    "market.messaging.transport=kafka",
    "spring.kafka.listener.auto-startup=false",
    "market.messaging.relay.interval-ms=3600000",
    "market.messaging.relay.wake-on-commit=false"
})
@DisplayName("US-1051 T02: purchase notices are written in the closing transaction and survive a Kafka outage")
class PurchaseNoticeOutboxIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String MARKET_EVENTS = "market.events";

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private OrderHoldService orderHoldService;

    @Autowired
    private OrderItemProvisionService orderItemProvisionService;

    @Autowired
    private OrderConfirmationService orderConfirmationService;

    @Autowired
    private OutboxRelayService outboxRelayService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        outboxEventRepository.deleteAll();
        when(kafkaTemplate.send(org.mockito.ArgumentMatchers.<ProducerRecord<String, String>>any()))
                .thenReturn(CompletableFuture.failedFuture(new KafkaException("broker unreachable")));
    }

    private OrderEntity seedOrder(OrderStatus status) {
        return orderRepository.save(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .orderRef(UUID.randomUUID())
                .courseId(COURSE_ID)
                .studentId(UUID.randomUUID().toString())
                .offerId(7L)
                .itemType(ItemType.SHIELD)
                .offerName("Escudo anti-error")
                .quantity(1)
                .appliedPrice(new BigDecimal("120.00"))
                .holdId("hld-" + UUID.randomUUID())
                .status(status)
                .idempotencyKey(UUID.randomUUID().toString())
                .build());
    }

    private List<OutboxEventEntity> noticeRowsOf(Long orderId) {
        return outboxEventRepository.findAll().stream()
                .filter(row -> orderId.equals(row.getAggregateId()))
                .filter(row -> row.getEventType().startsWith("PURCHASE_"))
                .toList();
    }

    private JsonNode singleNotice(OrderEntity order, String eventType) throws Exception {
        List<OutboxEventEntity> rows = noticeRowsOf(order.getId());
        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.getEventType()).isEqualTo(eventType);
            assertThat(row.getTopic()).isEqualTo(MARKET_EVENTS);
            assertThat(row.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_ORDER);
            assertThat(row.getMessageKey()).isNull();
            assertThat(row.isProcessed()).isFalse();
        });
        JsonNode envelope = objectMapper.readTree(rows.get(0).getPayload());
        assertThat(envelope.get("event_version").asInt()).isEqualTo(1);
        assertThat(envelope.get("producer").asText()).isEqualTo("market-service");
        JsonNode payload = envelope.get("payload");
        assertThat(payload.get("order_id").asText()).isEqualTo(order.getOrderRef().toString());
        assertThat(payload.get("student_id").asText()).isEqualTo(order.getStudentId());
        assertThat(payload.get("offer_id").asText()).isEqualTo("7");
        assertThat(payload.has("aggregate_order_id")).isFalse();
        assertThat(payload.has("aggregateOrderId")).isFalse();
        return payload;
    }

    private OrderStatus statusOf(Long orderId) {
        return orderRepository.findById(orderId).orElseThrow().getStatus();
    }

    @Test
    @DisplayName("HOLD_CONFIRMED closes the order and writes PURCHASE_CONFIRMED with the applied price")
    void confirmation_shouldWritePurchaseConfirmed() throws Exception {
        OrderEntity order = seedOrder(OrderStatus.ITEM_PROVISIONED);

        orderConfirmationService.applyConfirmResult(order.getId(),
                new BankHoldConfirmResultDto.Confirmed(new BigDecimal("120.00")));

        assertThat(statusOf(order.getId())).isEqualTo(OrderStatus.CONFIRMED);
        JsonNode payload = singleNotice(order, "PURCHASE_CONFIRMED");
        assertThat(payload.get("amount").asInt()).isEqualTo(120);
        assertThat(payload.get("hold_id").asText()).isEqualTo(order.getHoldId());
        assertThat(payload.get("confirmed_at").isTextual()).isTrue();
    }

    @Test
    @DisplayName("A hold rejected by the life cap closes the order and writes PURCHASE_FAILED(LIFE_CAP_REACHED)")
    void rejection_shouldWritePurchaseFailed() throws Exception {
        OrderEntity order = seedOrder(OrderStatus.HOLD_REQUESTED);

        orderHoldService.applyHoldResult(order.getId(),
                new BankHoldResultDto.Rejected("MAX_LIVES_REACHED", "cap"));

        assertThat(statusOf(order.getId())).isEqualTo(OrderStatus.REJECTED);
        JsonNode payload = singleNotice(order, "PURCHASE_FAILED");
        assertThat(payload.get("reason").asText()).isEqualTo("LIFE_CAP_REACHED");
        assertThat(payload.has("amount")).isFalse();
        assertThat(payload.get("failed_at").isTextual()).isTrue();
    }

    @Test
    @DisplayName("An expired hold closes the order and writes PURCHASE_FAILED(RESERVATION_EXPIRED)")
    void expiry_shouldWritePurchaseFailed() throws Exception {
        OrderEntity order = seedOrder(OrderStatus.HOLD_GRANTED);

        orderHoldService.expireGrantedHold(order.getId());

        assertThat(statusOf(order.getId())).isEqualTo(OrderStatus.EXPIRED);
        assertThat(singleNotice(order, "PURCHASE_FAILED").get("reason").asText())
                .isEqualTo("RESERVATION_EXPIRED");
    }

    @Test
    @DisplayName("A failed delivery closes the order and writes PURCHASE_FAILED(ITEM_DELIVERY_FAILED)")
    void failedDelivery_shouldWritePurchaseFailed() throws Exception {
        OrderEntity order = seedOrder(OrderStatus.ITEM_PROVISION_REQUESTED);

        orderItemProvisionService.failProvision(order.getId(), "ITEM_PROVISION_FAILED");

        assertThat(statusOf(order.getId())).isEqualTo(OrderStatus.CANCELLED);
        assertThat(singleNotice(order, "PURCHASE_FAILED").get("reason").asText())
                .isEqualTo("ITEM_DELIVERY_FAILED");
    }

    @Test
    @DisplayName("A hold released while waiting for the item writes PURCHASE_FAILED(RESERVATION_EXPIRED)")
    void releasedHoldDuringDelivery_shouldWritePurchaseFailed() throws Exception {
        OrderEntity order = seedOrder(OrderStatus.ITEM_PROVISION_REQUESTED);

        orderHoldService.cancelReleasedHold(order.getId());

        assertThat(statusOf(order.getId())).isEqualTo(OrderStatus.CANCELLED);
        assertThat(singleNotice(order, "PURCHASE_FAILED").get("reason").asText())
                .isEqualTo("RESERVATION_EXPIRED");
    }

    @Test
    @DisplayName("A rollback of the closing transaction leaves neither the final state nor the notice")
    void rollback_shouldLeaveNoNotice() {
        OrderEntity order = seedOrder(OrderStatus.HOLD_REQUESTED);

        transactionTemplate.executeWithoutResult(status -> {
            orderHoldService.expireHold(order.getId());
            status.setRollbackOnly();
        });

        assertThat(statusOf(order.getId())).isEqualTo(OrderStatus.HOLD_REQUESTED);
        assertThat(noticeRowsOf(order.getId())).isEmpty();
    }

    @Test
    @DisplayName("With Kafka down the purchase stays closed and its notice stays pending, keyed by the student")
    void kafkaDown_shouldKeepOrderClosedAndNoticePending() {
        OrderEntity order = seedOrder(OrderStatus.HOLD_REQUESTED);
        orderHoldService.expireHold(order.getId());

        outboxRelayService.relayPendingEvents();

        // atLeastOnce: the relay job's own startup tick may also try to send the row.
        verify(kafkaTemplate, atLeastOnce()).send(org.mockito.ArgumentMatchers.<ProducerRecord<String, String>>argThat(
                record -> MARKET_EVENTS.equals(record.topic()) && order.getStudentId().equals(record.key())));
        assertThat(statusOf(order.getId())).isEqualTo(OrderStatus.EXPIRED);
        assertThat(noticeRowsOf(order.getId())).singleElement()
                .satisfies(row -> assertThat(row.isProcessed()).isFalse());
    }
}
