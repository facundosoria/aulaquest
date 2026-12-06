package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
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

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Integration test for US-1051 T03: the same purchase outcome processed
 * twice leaves exactly one notice. Accounting answers go through the real
 * handler, both redelivered with the same {@code eventId} (deduplicated by
 * {@code processed_events}) and repeated with a new {@code eventId} (stopped
 * by the order's state guard); a delivery failure is repeated through the
 * {@code failProvision} seam until saga C's {@code ITEM_CREDIT_FAILED}
 * exists (US-7697 T05). Uses the
 * same {@code kafka} transport with the broker down as
 * {@code PurchaseNoticeOutboxIntegrationTest}, so nothing loops back.
 */
@SpringBootTest(properties = {
    "market.messaging.transport=kafka",
    "spring.kafka.listener.auto-startup=false",
    "market.messaging.relay.interval-ms=3600000",
    "market.messaging.relay.wake-on-commit=false"
})
@DisplayName("US-1051 T03: the same purchase outcome processed twice leaves a single notice")
class PurchaseNoticeIdempotencyIntegrationTest {

    private static final String ACCOUNTING = "accounting-service";

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private AccountingHoldEventHandler accountingHoldEventHandler;

    @Autowired
    private OrderHoldService orderHoldService;

    @Autowired
    private OrderItemProvisionService orderItemProvisionService;

    @Autowired
    private OrderConfirmationService orderConfirmationService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @BeforeEach
    void setUp() {
        outboxEventRepository.deleteAll();
        when(kafkaTemplate.send(org.mockito.ArgumentMatchers.<ProducerRecord<String, String>>any()))
                .thenReturn(CompletableFuture.failedFuture(new KafkaException("broker unreachable")));
    }

    private OrderEntity seedOrder(OrderStatus status) {
        return orderRepository.save(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .orderRef(UUID.randomUUID())
                .courseId("COURSE_PROG4_2026")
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

    private String commandIdOf(Long orderId, String commandType) {
        return outboxEventRepository.findAll().stream()
                .filter(row -> orderId.equals(row.getAggregateId()) && commandType.equals(row.getEventType()))
                .map(row -> row.getId().toString())
                .findFirst()
                .orElseThrow();
    }

    private List<String> noticeTypesOf(Long orderId) {
        return outboxEventRepository.findAll().stream()
                .filter(row -> orderId.equals(row.getAggregateId()))
                .map(OutboxEventEntity::getEventType)
                .filter(type -> type.startsWith("PURCHASE_"))
                .toList();
    }

    private static EventEnvelope<HoldEventDto> holdEvent(String eventType, String correlationId, String holdId,
            String reason) {
        return EventEnvelope.of(eventType, ACCOUNTING,
                new HoldEventDto(correlationId, holdId, null, reason, null, new BigDecimal("120.00")))
                .withOrganization(TestOrganizations.ORG_A);
    }

    private OrderEntity orderWithHoldCommand() {
        OrderEntity order = seedOrder(OrderStatus.CREATED);
        orderHoldService.requestHold(order.getId());
        return order;
    }

    @Test
    @DisplayName("The same HOLD_REJECTED redelivered with its eventId leaves one PURCHASE_FAILED")
    void sameRejectionRedelivered_shouldLeaveOneNotice() {
        OrderEntity order = orderWithHoldCommand();
        EventEnvelope<HoldEventDto> rejected = holdEvent("HOLD_REJECTED",
                commandIdOf(order.getId(), "HOLD_CREATE_REQUESTED"), null, "INSUFFICIENT_BALANCE");

        accountingHoldEventHandler.handle(rejected);
        accountingHoldEventHandler.handle(rejected);

        assertThat(noticeTypesOf(order.getId())).containsExactly("PURCHASE_FAILED");
    }

    @Test
    @DisplayName("The same rejection repeated with a new eventId leaves one PURCHASE_FAILED")
    void sameRejectionRepeated_shouldLeaveOneNotice() {
        OrderEntity order = orderWithHoldCommand();
        String commandId = commandIdOf(order.getId(), "HOLD_CREATE_REQUESTED");

        accountingHoldEventHandler.handle(holdEvent("HOLD_REJECTED", commandId, null, "ACCOUNT_INACTIVE"));
        accountingHoldEventHandler.handle(holdEvent("HOLD_REJECTED", commandId, null, "ACCOUNT_INACTIVE"));

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.REJECTED);
        assertThat(noticeTypesOf(order.getId())).containsExactly("PURCHASE_FAILED");
    }

    @Test
    @DisplayName("The same HOLD_CONFIRMED repeated, then a late reconciliation, leave one PURCHASE_CONFIRMED")
    void sameConfirmationRepeated_shouldLeaveOneNotice() {
        OrderEntity order = seedOrder(OrderStatus.ITEM_PROVISIONED);
        orderConfirmationService.confirmOrder(order.getId());
        String commandId = commandIdOf(order.getId(), "HOLD_CONFIRM_REQUESTED");
        EventEnvelope<HoldEventDto> confirmed = holdEvent("HOLD_CONFIRMED", commandId, order.getHoldId(), null);

        accountingHoldEventHandler.handle(confirmed);
        accountingHoldEventHandler.handle(confirmed);
        accountingHoldEventHandler.handle(holdEvent("HOLD_CONFIRMED", commandId, order.getHoldId(), null));
        orderConfirmationService.reconcileHoldStatus(order.getId());

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.CONFIRMED);
        assertThat(noticeTypesOf(order.getId())).containsExactly("PURCHASE_CONFIRMED");
    }

    @Test
    @DisplayName("The same delivery failure repeated, then the hold release, leave one PURCHASE_FAILED")
    void sameDeliveryFailureRepeated_shouldLeaveOneNotice() {
        OrderEntity order = seedOrder(OrderStatus.ITEM_PROVISION_REQUESTED);

        orderItemProvisionService.failProvision(order.getId(), "ITEM_PROVISION_FAILED");
        orderItemProvisionService.failProvision(order.getId(), "ITEM_PROVISION_FAILED");
        accountingHoldEventHandler.handle(holdEvent("HOLD_RELEASED", null, order.getHoldId(), null));

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.CANCELLED);
        assertThat(noticeTypesOf(order.getId())).containsExactly("PURCHASE_FAILED");
    }

    @Test
    @DisplayName("HOLD_EXPIRED received twice leaves one PURCHASE_FAILED, though both expiry seams run each time")
    void sameExpiryRepeated_shouldLeaveOneNotice() {
        OrderEntity order = seedOrder(OrderStatus.HOLD_GRANTED);

        accountingHoldEventHandler.handle(holdEvent("HOLD_EXPIRED", null, order.getHoldId(), null));
        accountingHoldEventHandler.handle(holdEvent("HOLD_EXPIRED", null, order.getHoldId(), null));

        assertThat(orderRepository.findById(order.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.EXPIRED);
        assertThat(noticeTypesOf(order.getId())).containsExactly("PURCHASE_FAILED");
    }
}
