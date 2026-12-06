package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestProcessedEvents;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockAccountingEquipSummaryClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderStatusEventDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AccountingServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.LifeCapReachedException;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldKafkaListener;
import ar.edu.utn.frc.tup.p4.listeners.AccountingLifePurchaseEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.SagaEventParser;
import ar.edu.utn.frc.tup.p4.mappers.OrderMapper;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderSettlementMark;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.impl.LifePurchaseMetrics;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * BDD scenarios of the life-purchase saga agreed with Accounting (US-6268
 * T05), run end to end on the mock transport with the real services,
 * repositories and outbox, and the mock Accounting/Banco sentinels:
 *
 * <ol>
 *   <li>Life cap reached: rejected before the hold, nothing charged.</li>
 *   <li>Purchase within the cap: hold confirmed, then
 *   {@code LIFE_PURCHASE_CONFIRMED} with the hold's {@code orderId} and
 *   {@code courseId}.</li>
 *   <li>Accounting rejects the credit: the order is marked charged but not
 *   credited, once, even if the event is redelivered.</li>
 *   <li>Prevention: no {@code LIFE_PURCHASE_CONFIRMED} after a rejected hold.</li>
 *   <li>Accounting unavailable: fails with 503 without hold or order.</li>
 *   <li>Partial cap exceeded: rejected before hold with remaining capacity.</li>
 *   <li>Student without account: passes pre-validation, hold rejected.</li>
 *   <li>Accounting rejects credit with ACCOUNT_NOT_FOUND: marks order.</li>
 * </ol>
 */
@SpringBootTest
@DisplayName("US-6268 T05: saga de compra de vidas acordada con Accounting")
class LifePurchaseSagaBddIntegrationTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @MockitoBean
    private GatewayCourseLifeParametersClient courseLifeParametersClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
        when(courseLifeParametersClient.getMaxLives(anyString())).thenReturn(3);
    }


    private static final String COURSE_ID = "COURSE_6268_BDD";

    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(10);

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private AccountingHoldEventHandler accountingHoldEventHandler;

    @Autowired
    private AccountingLifePurchaseEventHandler accountingLifePurchaseEventHandler;

    @Autowired
    private SagaEventParser sagaEventParser;

    @Autowired
    private MeterRegistry meterRegistry;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private Long lifeOfferId;

    @BeforeEach
    void persistLifeOffer() {
        lifeOfferId = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tpl-life-" + UUID.randomUUID())
                .itemType(ItemType.LIFE)
                .customName("Vida extra")
                .coinPrice(100)
                .livesGranted(1)
                .active(true)
                .deleted(false)
                .build()).getId();
    }

    @AfterEach
    void cleanUp() {
        orderRepository.deleteAll();
        offerRepository.deleteAll();
        outboxEventRepository.deleteAll();
        processedEventRepository.deleteAll();
    }

    private PurchaseOrderRequestDto request() {
        return PurchaseOrderRequestDto.builder()
                .offerId(lifeOfferId)
                .idempotencyKey("6268-t05-" + UUID.randomUUID())
                .build();
    }

    private OrderEntity awaitStatus(Long orderId, OrderStatus status) {
        await().atMost(AWAIT_TIMEOUT).until(() ->
                orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow().getStatus() == status);
        return orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
    }

    private List<OutboxEventEntity> outboxRows(Long orderId) {
        return outboxEventRepository.findAll().stream()
                .filter(row -> orderId.equals(row.getAggregateId()))
                .toList();
    }

    private OutboxEventEntity outboxRow(Long orderId, String eventType) {
        return outboxRows(orderId).stream()
                .filter(row -> eventType.equals(row.getEventType()))
                .findFirst()
                .orElse(null);
    }

    private JsonNode payloadOf(OutboxEventEntity row) throws Exception {
        return objectMapper.readTree(row.getPayload()).get("payload");
    }

    private Long confirmedLifeOrder(String studentId) {
        Long orderId = Long.valueOf(purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, studentId, request()).getOrderId());
        awaitStatus(orderId, OrderStatus.CONFIRMED);
        await().atMost(AWAIT_TIMEOUT).until(() -> outboxRow(orderId, "LIFE_PURCHASE_CONFIRMED") != null);
        return orderId;
    }

    private double uncreditedCount(LifeCreditRejectionReason reason) {
        Counter counter = meterRegistry.find(LifePurchaseMetrics.UNCREDITED_METRIC).tag("reason", reason.name())
                .counter();
        return counter == null ? 0.0 : counter.count();
    }

    @Test
    @DisplayName("Escenario 1 - Dado un alumno con el máximo de vidas, cuando compra una vida, "
            + "entonces se rechaza con LIFE_CAP_REACHED antes del hold y no se cobra nada")
    void scenario1_lifeCapReached_rejectedBeforeHoldWithoutCharge() {
        long ordersBefore = orderRepository.count();

        assertThatThrownBy(() -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID,
                MockAccountingEquipSummaryClient.AT_LIFE_CAP_STUDENT_ID, request()))
                .isInstanceOfSatisfying(LifeCapReachedException.class, ex -> {
                    assertThat(ex.getReason()).isEqualTo(OrderRejectionReason.LIFE_CAP_REACHED);
                    assertThat(ex.getRemainingLives()).isZero();
                })
                .hasMessageContaining("No se te cobró nada");

        assertThat(orderRepository.count()).isEqualTo(ordersBefore);
        assertThat(orderRepository.findAll())
                .noneMatch(order -> MockAccountingEquipSummaryClient.AT_LIFE_CAP_STUDENT_ID.equals(
                        order.getStudentId()));
        assertThat(outboxEventRepository.findAll().stream()
                .noneMatch(row -> row.getPayload().contains(
                        MockAccountingEquipSummaryClient.AT_LIFE_CAP_STUDENT_ID))).isTrue();
    }

    @Test
    @DisplayName("Escenario 2 - Dado un alumno con cupo, cuando compra una vida, entonces el hold se confirma y "
            + "LIFE_PURCHASE_CONFIRMED sale tras confirmación, con el mismo orderId UUID y courseId que el hold")
    void scenario2_withinCap_confirmedAfterHoldWithSameIdentifiers() throws Exception {
        Long orderId = confirmedLifeOrder(MockAccountingEquipSummaryClient.ONE_LIFE_LEFT_STUDENT_ID);
        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();

        OutboxEventEntity hold = outboxRow(orderId, "HOLD_CREATE_REQUESTED");
        OutboxEventEntity confirm = outboxRow(orderId, "HOLD_CONFIRM_REQUESTED");
        OutboxEventEntity life = outboxRow(orderId, "LIFE_PURCHASE_CONFIRMED");
        assertThat(hold).isNotNull();
        assertThat(confirm).isNotNull();
        assertThat(life).isNotNull();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(life.getCreatedAt()).isAfterOrEqualTo(confirm.getCreatedAt());
        assertThat(life.getTopic()).isEqualTo("market.events");

        JsonNode holdPayload = payloadOf(hold);
        JsonNode lifePayload = payloadOf(life);
        assertThat(lifePayload.get("order_id").asText())
                .isEqualTo(holdPayload.get("order_id").asText())
                .isEqualTo(order.getOrderRef().toString())
                .hasSizeLessThanOrEqualTo(36);
        assertThat(lifePayload.get("course_id").asText()).isEqualTo(holdPayload.get("course_id").asText())
                .isEqualTo(COURSE_ID);
        assertThat(lifePayload.get("quantity").asInt()).isEqualTo(1);
        assertThat(order.isSettledUncredited()).isFalse();
    }

    @Test
    @DisplayName("Escenario 3 - Dada una compra de vidas cobrada, cuando Accounting publica LIFE_PURCHASE_REJECTED "
            + "(ACCOUNT_INACTIVE) dos veces, entonces la orden queda cobrada sin acreditar una sola vez")
    void scenario3_accountingRejectsCredit_orderSettledUncreditedOnce() throws Exception {
        Long orderId = confirmedLifeOrder("usr-student-6268-t05");
        OrderEntity confirmed = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        double before = uncreditedCount(LifeCreditRejectionReason.ACCOUNT_INACTIVE);
        UUID eventId = UUID.randomUUID();

        OutboxEventEntity lifeRow = outboxRow(orderId, "LIFE_PURCHASE_CONFIRMED");
        assertThat(lifeRow).isNotNull();
        JsonNode lifeEnvelope = objectMapper.readTree(lifeRow.getPayload());
        String publishedOrderId = lifeEnvelope.get("payload").get("order_id").asText();
        String lifeEventId = lifeEnvelope.get("event_id").asText();

        String message = """
                {"event_id":"%s","event_type":"LIFE_PURCHASE_REJECTED","event_version":1,
                 "timestamp":"2026-10-04T12:00:00Z","producer":"tema-08-accounting-service",
                 "payload":{"order_id":"%s","student_id":"%s","course_id":"%s","quantity":1,
                            "reason":"ACCOUNT_INACTIVE","message":"La cuenta está inactiva",
                            "correlation_id":"%s"}}
                """.formatted(eventId, publishedOrderId, confirmed.getStudentId(), COURSE_ID, lifeEventId);
        AccountingHoldKafkaListener listener = new AccountingHoldKafkaListener(
                sagaEventParser, accountingHoldEventHandler, accountingLifePurchaseEventHandler);

        listener.onMessage(message, TestOrganizations.ORG_A.toString().getBytes(StandardCharsets.UTF_8));
        listener.onMessage(message, TestOrganizations.ORG_A.toString().getBytes(StandardCharsets.UTF_8));

        OrderEntity marked = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertThat(marked.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(marked.getSettlementMark()).isEqualTo(OrderSettlementMark.SETTLED_UNCREDITED);
        assertThat(marked.getUncreditedReason()).isEqualTo(LifeCreditRejectionReason.ACCOUNT_INACTIVE);
        assertThat(TestProcessedEvents.contains(processedEventRepository, eventId)).isTrue();
        assertThat(uncreditedCount(LifeCreditRejectionReason.ACCOUNT_INACTIVE)).isEqualTo(before + 1);

        OrderStatusEventDto frame = purchaseOrderService.findOrder(TestOrganizations.ORG_A, orderId);
        assertThat(frame.getStatus()).isEqualTo("SETTLED_UNCREDITED");
        assertThat(frame.getMessage()).isEqualTo(OrderMapper.SETTLED_UNCREDITED_REASON);
    }

    @Test
    @DisplayName("Escenario 3b - Accounting publica LIFE_PURCHASE_REJECTED con ACCOUNT_NOT_FOUND")
    void scenario3b_accountingRejectsAccountNotFound_orderSettledUncredited() throws Exception {
        Long orderId = confirmedLifeOrder("usr-student-6268-notfound");
        OrderEntity confirmed = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        double before = uncreditedCount(LifeCreditRejectionReason.ACCOUNT_NOT_FOUND);
        UUID eventId = UUID.randomUUID();

        OutboxEventEntity lifeRow = outboxRow(orderId, "LIFE_PURCHASE_CONFIRMED");
        assertThat(lifeRow).isNotNull();
        JsonNode lifeEnvelope = objectMapper.readTree(lifeRow.getPayload());
        String publishedOrderId = lifeEnvelope.get("payload").get("order_id").asText();
        String lifeEventId = lifeEnvelope.get("event_id").asText();

        String message = """
                {"event_id":"%s","event_type":"LIFE_PURCHASE_REJECTED","event_version":1,
                 "timestamp":"2026-10-04T12:00:00Z","producer":"tema-08-accounting-service",
                 "payload":{"order_id":"%s","student_id":"%s","course_id":"%s","quantity":1,
                            "reason":"ACCOUNT_NOT_FOUND","message":"Cuenta no encontrada",
                            "correlation_id":"%s"}}
                """.formatted(eventId, publishedOrderId, confirmed.getStudentId(), COURSE_ID, lifeEventId);
        AccountingHoldKafkaListener listener = new AccountingHoldKafkaListener(
                sagaEventParser, accountingHoldEventHandler, accountingLifePurchaseEventHandler);

        listener.onMessage(message, TestOrganizations.ORG_A.toString().getBytes(StandardCharsets.UTF_8));

        OrderEntity marked = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertThat(marked.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(marked.getSettlementMark()).isEqualTo(OrderSettlementMark.SETTLED_UNCREDITED);
        assertThat(marked.getUncreditedReason()).isEqualTo(LifeCreditRejectionReason.ACCOUNT_NOT_FOUND);
        assertThat(uncreditedCount(LifeCreditRejectionReason.ACCOUNT_NOT_FOUND)).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("Prevención - Dado un hold rechazado por saldo, cuando termina la saga, entonces nunca se "
            + "publica LIFE_PURCHASE_CONFIRMED")
    void prevention_noLifeEventAfterRejectedHold() {
        Long orderId = Long.valueOf(purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID,
                MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID, request()).getOrderId());

        awaitStatus(orderId, OrderStatus.REJECTED_INSUFFICIENT_FUNDS);

        assertThat(outboxRow(orderId, "HOLD_CREATE_REQUESTED")).isNotNull();
        assertThat(outboxRows(orderId)).noneMatch(row -> "LIFE_PURCHASE_CONFIRMED".equals(row.getEventType())
                || "HOLD_CONFIRM_REQUESTED".equals(row.getEventType()));
    }

    @Test
    @DisplayName("Accounting no disponible - Cuando equip-summary da timeout, se lanza 503 sin crear orden ni hold")
    void accountingUnavailable_failsWithServiceUnavailableWithoutHold() {
        long ordersBefore = orderRepository.count();

        assertThatThrownBy(() -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID,
                MockAccountingEquipSummaryClient.ACCOUNTING_TIMEOUT_STUDENT_ID, request()))
                .isInstanceOf(AccountingServiceUnavailableException.class);

        assertThat(orderRepository.count()).isEqualTo(ordersBefore);
        assertThat(outboxEventRepository.findAll().stream()
                .noneMatch(row -> row.getPayload().contains(
                        MockAccountingEquipSummaryClient.ACCOUNTING_TIMEOUT_STUDENT_ID))).isTrue();
    }

    @Test
    @DisplayName("Cupo parcial insuficiente - Oferta de 2 vidas con cupo de 1 se rechaza sin cobro")
    void partialCapExceeded_rejectedWithoutHold() {
        Long twoLivesOfferId = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tpl-life-2-" + UUID.randomUUID())
                .itemType(ItemType.LIFE)
                .customName("Pack 2 vidas")
                .coinPrice(180)
                .livesGranted(2)
                .active(true)
                .deleted(false)
                .build()).getId();

        PurchaseOrderRequestDto partialRequest = PurchaseOrderRequestDto.builder()
                .offerId(twoLivesOfferId)
                .idempotencyKey("6268-t05-partial-" + UUID.randomUUID())
                .build();

        assertThatThrownBy(() -> purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID,
                MockAccountingEquipSummaryClient.ONE_LIFE_LEFT_STUDENT_ID, partialRequest))
                .isInstanceOfSatisfying(LifeCapReachedException.class, ex -> {
                    assertThat(ex.getReason()).isEqualTo(OrderRejectionReason.LIFE_CAP_REACHED);
                    assertThat(ex.getRemainingLives()).isEqualTo(1);
                });
    }

    @Test
    @DisplayName("Alumno sin cuenta - Pasa validación preventiva pero el hold se rechaza sin emitir confirmación")
    void noAccountStudent_holdRejectedWithoutLifeConfirmed() {
        Long orderId = Long.valueOf(purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID,
                MockAccountingEquipSummaryClient.NO_ACCOUNT_STUDENT_ID, request()).getOrderId());

        OrderEntity order = awaitStatus(orderId, OrderStatus.REJECTED);

        assertThat(order.getRejectionReason()).isEqualTo(OrderRejectionReason.ACCOUNT_NOT_FOUND);
        assertThat(outboxRows(orderId)).noneMatch(row -> "LIFE_PURCHASE_CONFIRMED".equals(row.getEventType()));
    }
}
