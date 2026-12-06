package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.impl.MockOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.services.PurchaseNoticeContract.assertFailedNotice;
import static ar.edu.utn.frc.tup.p4.services.PurchaseNoticeContract.noticeRowsOf;
import static ar.edu.utn.frc.tup.p4.services.PurchaseNoticeContract.singleNotice;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * End-to-end tests for US-1051 T04 with the Proposal C delivery path
 * ({@code market.events.item-confirmed.enabled=true}): the item is
 * delivered through {@code ITEM_CONFIRMED} and Accounting's
 * {@code ITEM_CREDITED} before the hold is confirmed. On the {@code mock}
 * transport, the confirmed purchase and the failed delivery each leave
 * exactly one notice with the contract payload.
 */
@SpringBootTest(properties = "market.events.item-confirmed.enabled=true")
@DisplayName("US-1051 T04: purchase notices end to end on the mock transport (Proposal C delivery)")
class PurchaseNoticeProposalCScenariosIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration AWAIT_POLL_INTERVAL = Duration.ofMillis(50);

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private AccountingHoldEventHandler accountingHoldEventHandler;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }

    private Long buyShield(String studentId) {
        Long offerId = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-notice-proposal-c")
                .itemType(ItemType.SHIELD)
                .customName("Escudo anti-error")
                .coinPrice(120)
                .active(true)
                .deleted(false)
                .build()).getId();
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-notice-c-" + UUID.randomUUID())
                .build();
        return Long.valueOf(purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, studentId, request).getOrderId());
    }

    private OrderEntity awaitStatus(Long orderId, OrderStatus status) {
        await().atMost(AWAIT_TIMEOUT).pollInterval(AWAIT_POLL_INTERVAL)
                .until(() -> orderRepository.findById(orderId).orElseThrow().getStatus() == status);
        return orderRepository.findById(orderId).orElseThrow();
    }

    @Test
    @DisplayName("Confirmed purchase after ITEM_CREDITED: one PURCHASE_CONFIRMED")
    void confirmedPurchase_shouldLeaveOnePurchaseConfirmed() throws Exception {
        String studentId = "student-" + UUID.randomUUID().toString().substring(9);
        OrderEntity order = awaitStatus(buyShield(studentId), OrderStatus.CONFIRMED);

        assertThat(singleNotice(outboxEventRepository, objectMapper, order, "PURCHASE_CONFIRMED")
                .get("amount").asInt()).isEqualTo(120);
    }

    @Test
    @DisplayName("No ITEM_CREDITED and authoritative hold release: one PURCHASE_FAILED(RESERVATION_EXPIRED)")
    void creditTimeoutThenHoldReleased_shouldLeaveOneReservationExpired() throws Exception {
        OrderEntity waiting = awaitStatus(buyShield(MockOrderEventPublisher.ITEM_CREDIT_TIMEOUT_STUDENT_ID),
                OrderStatus.ITEM_PROVISION_REQUESTED);
        assertThat(noticeRowsOf(outboxEventRepository, waiting.getId())).isEmpty();

        accountingHoldEventHandler.handle(EventEnvelope.of("HOLD_RELEASED", "accounting-service",
                new HoldEventDto(null, waiting.getHoldId(), null, "TTL_EXPIRED", null, null))
                .withOrganization(TestOrganizations.ORG_A));

        OrderEntity cancelled = awaitStatus(waiting.getId(), OrderStatus.CANCELLED);
        assertThat(cancelled.getCancellationReason()).isEqualTo(OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
        assertFailedNotice(outboxEventRepository, objectMapper, cancelled, "RESERVATION_EXPIRED");
        assertThat(outboxEventRepository.findByAggregateIdAndEventType(cancelled.getId(), "ITEM_REVOKE_REQUESTED"))
                .hasSize(1);
        assertThat(outboxEventRepository.findByAggregateIdAndEventType(cancelled.getId(), "HOLD_RELEASE_REQUESTED"))
                .isEmpty();
    }
}
