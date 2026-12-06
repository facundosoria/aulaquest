package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import ar.edu.utn.frc.tup.p4.dtos.events.ExternalId;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.awaitility.Awaitility.await;

/**
 * End-to-end check of the identifier agreement with Accounting (US-6268 T03):
 * a life purchase's {@code HOLD_CREATE_REQUESTED} and
 * {@code LIFE_PURCHASE_CONFIRMED} carry the same {@code orderId} (the order's
 * canonical UUID, at most 36 characters) and the same {@code courseId}, and
 * the life event's {@code quantity} is at least 1. Runs the real saga on the
 * mock transport and reads both rows from the outbox, for a new order and for
 * a legacy order persisted before {@code order_ref} existed.
 */
@SpringBootTest
@DisplayName("US-6268 T03: orderId y courseId unificados entre el hold y LIFE_PURCHASE_CONFIRMED")
class LifePurchaseOrderIdConsistencyIntegrationTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @MockitoBean
    private GatewayCourseLifeParametersClient courseLifeParametersClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
        when(courseLifeParametersClient.getMaxLives(anyString())).thenReturn(3);
    }


    private static final String COURSE_ID = "COURSE_6268_ORDER_ID";

    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(10);

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private OrderHoldService orderHoldService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final List<Long> orderIds = new ArrayList<>();

    private Long offerId;

    @BeforeEach
    void persistLifeOffer() {
        offerId = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tpl-life-" + UUID.randomUUID())
                .itemType(ItemType.LIFE)
                .customName("Vida extra")
                .coinPrice(100)
                .livesGranted(2)
                .active(true)
                .deleted(false)
                .build()).getId();
    }

    @AfterEach
    void cleanUp() {
        await().atMost(AWAIT_TIMEOUT).until(() -> orderIds.stream().allMatch(this::isSettled));
        jdbcTemplate.update("DELETE FROM outbox_events WHERE aggregate_id IN (" + placeholders() + ")",
                orderIds.toArray());
        orderRepository.deleteAllById(orderIds);
        offerRepository.deleteById(offerId);
    }

    @Test
    @DisplayName("Dada una compra de vidas confirmada, el hold y el evento de vidas comparten orderId UUID y courseId")
    void holdAndLifeEventShareOrderIdAndCourseId() throws Exception {
        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, "usr-student-6268",
                PurchaseOrderRequestDto.builder().offerId(offerId).idempotencyKey("6268-t03-" + UUID.randomUUID()).build());
        Long orderId = Long.valueOf(response.getOrderId());
        orderIds.add(orderId);

        assertSameIdentifiers(orderId);
    }

    @Test
    @DisplayName("Dada una orden legada sin order_ref, el UUID asignado al pedir el hold se persiste y el evento de vidas lo reutiliza")
    void legacyOrderWithoutOrderRef_usesTheSameUuidInHoldAndLifeEvent() throws Exception {
        OrderEntity legacy = orderRepository.save(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId("usr-student-6268-legacy")
                .offerId(offerId)
                .itemType(ItemType.LIFE)
                .appliedPrice(new BigDecimal("100.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("6268-t03-legacy-" + UUID.randomUUID())
                .deleted(false)
                .build());
        orderIds.add(legacy.getId());
        jdbcTemplate.update("UPDATE orders SET order_ref = NULL WHERE id = ?", legacy.getId());

        orderHoldService.requestHold(legacy.getId());

        assertSameIdentifiers(legacy.getId());
    }

    private void assertSameIdentifiers(Long orderId) throws Exception {
        await().atMost(AWAIT_TIMEOUT).until(() -> outboxRow(orderId, "LIFE_PURCHASE_CONFIRMED") != null);
        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(order.getOrderRef()).as("orderRef persisted").isNotNull();

        JsonNode hold = payloadOf(outboxRow(orderId, "HOLD_CREATE_REQUESTED"));
        JsonNode life = payloadOf(outboxRow(orderId, "LIFE_PURCHASE_CONFIRMED"));

        String expectedOrderId = order.getOrderRef().toString();
        assertThat(hold.get("order_id").asText()).isEqualTo(expectedOrderId);
        assertThat(life.get("order_id").asText()).isEqualTo(expectedOrderId);
        assertThat(expectedOrderId).hasSizeLessThanOrEqualTo(ExternalId.MAX_LENGTH);
        assertThat(UUID.fromString(expectedOrderId).toString()).isEqualTo(expectedOrderId);

        assertThat(hold.get("course_id").asText()).isEqualTo(COURSE_ID);
        assertThat(life.get("course_id").asText()).isEqualTo(COURSE_ID);
        assertThat(life.get("student_id").asText()).isEqualTo(hold.get("student_id").asText());
        assertThat(life.get("quantity").asInt()).isEqualTo(2).isGreaterThanOrEqualTo(1);
        assertThat(life.has("aggregate_order_id")).isFalse();
        assertThat(life.has("aggregateOrderId")).isFalse();
    }

    private boolean isSettled(Long orderId) {
        return orderRepository.findById(orderId)
                .map(order -> order.getStatus() == OrderStatus.CONFIRMED || order.getStatus() == OrderStatus.CANCELLED)
                .orElse(true);
    }

    private String placeholders() {
        return String.join(",", java.util.Collections.nCopies(orderIds.size(), "?"));
    }

    private OutboxEventEntity outboxRow(Long orderId, String eventType) {
        return outboxEventRepository.findByAggregateIdAndEventType(orderId, eventType).stream()
                .findFirst()
                .orElse(null);
    }

    private JsonNode payloadOf(OutboxEventEntity row) throws Exception {
        assertThat(row).isNotNull();
        return objectMapper.readTree(row.getPayload()).get("payload");
    }
}
