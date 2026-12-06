package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.impl.MockOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditedEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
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

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * End-to-end saga integration test for Proposal C with Accounting contract
 * (US-5193 T05, T06; US-7697 T01: {@code ITEM_CONFIRMED} is the only path).
 */
@SpringBootTest
@DisplayName("US-5193 T05/T06: Proposal C saga with Accounting ITEM_CONFIRMED and ITEM_CREDITED")
class PurchaseOrderProposalCSagaIntegrationTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private AccountingItemCreditedEventHandler itemCreditedEventHandler;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration AWAIT_POLL_INTERVAL = Duration.ofMillis(50);
    private static final int SHIELD_CHARGES = 3;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }

    private Long persistOfferId() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-proposal-c")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Mágico")
                .coinPrice(200)
                .charges(SHIELD_CHARGES)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .active(true)
                .deleted(false)
                .build();
        return offerRepository.save(offer).getId();
    }

    private OrderEntity awaitTerminalStatus(Long orderId, OrderStatus... terminalStatuses) {
        await().atMost(AWAIT_TIMEOUT).pollInterval(AWAIT_POLL_INTERVAL).until(() -> {
            OrderEntity reloaded = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
            for (OrderStatus terminal : terminalStatuses) {
                if (reloaded.getStatus() == terminal) {
                    return true;
                }
            }
            return false;
        });
        return orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
    }

    @Test
    @DisplayName("Proposal C: full saga reaches CONFIRMED via ITEM_CONFIRMED -> ITEM_CREDITED loopback")
    void createOrder_shouldReachConfirmed_viaItemCreditedLoopback() {
        Long offerId = persistOfferId();
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-proposal-c-" + System.nanoTime())
                .build();

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, "usr-student-001", request);

        assertEquals("PROCESSING", response.getStatus());
        Long orderId = Long.valueOf(response.getOrderId());
        OrderEntity reloaded = awaitTerminalStatus(orderId, OrderStatus.CONFIRMED);
        assertEquals(OrderStatus.CONFIRMED, reloaded.getStatus());
        assertNotNull(reloaded.getHoldId());
    }

    @Test
    @DisplayName("Deduplication: redelivery of ITEM_CREDITED with identical eventId is a no-op")
    void redeliverItemCredited_withSameEventId_shouldBeIgnored() {
        Long offerId = persistOfferId();
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-proposal-c-dedupe-" + System.nanoTime())
                .build();

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, "usr-student-001", request);
        Long orderId = Long.valueOf(response.getOrderId());
        OrderEntity reloaded = awaitTerminalStatus(orderId, OrderStatus.CONFIRMED);
        assertEquals(OrderStatus.CONFIRMED, reloaded.getStatus());

        UUID eventId = UUID.randomUUID();
        ItemCreditedPayloadDto payload = new ItemCreditedPayloadDto(
                reloaded.getStudentId(),
                reloaded.getCourseId(),
                "item-mock-inst-99",
                "Escudo Mágico",
                ItemType.SHIELD,
                reloaded.bankOrderId());

        EventEnvelope<ItemCreditedPayloadDto> envelope = new EventEnvelope<>(
                eventId,
                AccountingItemCreditedEventHandler.EVENT_TYPE_ITEM_CREDITED,
                1,
                Instant.now(),
                "accounting-service",
                payload).withOrganization(TestOrganizations.ORG_A);

        // First delivery: processedEventService records eventId
        itemCreditedEventHandler.handle(envelope);

        // Second delivery with identical eventId: dedupe short-circuits
        itemCreditedEventHandler.handle(envelope);

        OrderEntity finalState = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertEquals(OrderStatus.CONFIRMED, finalState.getStatus());
    }

    @Test
    @DisplayName("US-7697 T01: a SHIELD purchase writes one ITEM_CONFIRMED outbox row on market.events with "
            + "the DEC-020 mechanics, and no ITEM_PROVISION_* row")
    void createOrder_shouldWriteItemConfirmedWithMechanics_andNoItemProvisionRow() throws Exception {
        Long offerId = persistOfferId();
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-proposal-c-outbox-" + System.nanoTime())
                .build();

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, "usr-student-001", request);
        Long orderId = Long.valueOf(response.getOrderId());
        awaitTerminalStatus(orderId, OrderStatus.CONFIRMED);

        List<OutboxEventEntity> itemConfirmed =
                outboxEventRepository.findByAggregateIdAndEventType(orderId, "ITEM_CONFIRMED");
        assertEquals(1, itemConfirmed.size());
        assertEquals("market.events", itemConfirmed.get(0).getTopic());
        JsonNode payload = objectMapper.readTree(itemConfirmed.get(0).getPayload()).get("payload");
        assertEquals(SHIELD_CHARGES, payload.get("max_charges").asInt());
        assertEquals("PRACTICAL_ONLY", payload.get("applicable_challenge_scope").asText());
        assertEquals(String.valueOf(offerId), payload.get("catalog_item_id").asText());

        boolean anyItemProvisionRow = outboxEventRepository.findAll().stream()
                .filter(row -> orderId.equals(row.getAggregateId()))
                .anyMatch(row -> row.getEventType().startsWith("ITEM_PROVISION"));
        assertFalse(anyItemProvisionRow, "the Inventario ITEM_PROVISION_* commands are retired");
    }

    @Test
    @DisplayName("Proposal C: order reaches CONFIRMED when ITEM_CREDITED uses legacy numeric sourceReferenceId")
    void createOrder_shouldReachConfirmed_viaLegacyNumericSourceReferenceId() {
        Long offerId = persistOfferId();
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-proposal-c-numeric-" + System.nanoTime())
                .build();

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(TestOrganizations.ORG_A, 
                COURSE_ID, MockOrderEventPublisher.ITEM_CREDIT_TIMEOUT_STUDENT_ID, request);
        Long orderId = Long.valueOf(response.getOrderId());

        OrderEntity waiting = awaitTerminalStatus(orderId, OrderStatus.ITEM_PROVISION_REQUESTED);
        assertEquals(OrderStatus.ITEM_PROVISION_REQUESTED, waiting.getStatus());

        ItemCreditedPayloadDto payload = new ItemCreditedPayloadDto(
                waiting.getStudentId(),
                waiting.getCourseId(),
                "item-mock-inst-numeric-fallback",
                "Escudo Mágico",
                ItemType.SHIELD,
                String.valueOf(orderId));

        EventEnvelope<ItemCreditedPayloadDto> envelope = new EventEnvelope<>(
                UUID.randomUUID(),
                AccountingItemCreditedEventHandler.EVENT_TYPE_ITEM_CREDITED,
                1,
                Instant.now(),
                "accounting-service",
                payload).withOrganization(TestOrganizations.ORG_A);

        itemCreditedEventHandler.handle(envelope);

        OrderEntity reloaded = awaitTerminalStatus(orderId, OrderStatus.CONFIRMED);
        assertEquals(OrderStatus.CONFIRMED, reloaded.getStatus());
        assertNotNull(reloaded.getHoldId());
    }

    @Test
    @DisplayName("Terminal order: ITEM_CREDITED on an already CONFIRMED order with a new eventId is a no-op")
    void itemCredited_onAlreadyConfirmedOrder_withNewEventId_isNoOp() {
        Long offerId = persistOfferId();
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-proposal-c-terminal-" + System.nanoTime())
                .build();

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(TestOrganizations.ORG_A, COURSE_ID, "usr-student-001", request);
        Long orderId = Long.valueOf(response.getOrderId());
        OrderEntity reloaded = awaitTerminalStatus(orderId, OrderStatus.CONFIRMED);
        assertEquals(OrderStatus.CONFIRMED, reloaded.getStatus());

        int initialHoldConfirmRows =
                outboxEventRepository.findByAggregateIdAndEventType(orderId, "HOLD_CONFIRM_REQUESTED").size();

        ItemCreditedPayloadDto payload = new ItemCreditedPayloadDto(
                reloaded.getStudentId(),
                reloaded.getCourseId(),
                "item-mock-inst-terminal",
                "Escudo Mágico",
                ItemType.SHIELD,
                reloaded.bankOrderId());

        EventEnvelope<ItemCreditedPayloadDto> envelope = new EventEnvelope<>(
                UUID.randomUUID(),
                AccountingItemCreditedEventHandler.EVENT_TYPE_ITEM_CREDITED,
                1,
                Instant.now(),
                "accounting-service",
                payload).withOrganization(TestOrganizations.ORG_A);

        itemCreditedEventHandler.handle(envelope);

        OrderEntity finalState = orderRepository.findByIdAndDeletedFalse(orderId).orElseThrow();
        assertEquals(OrderStatus.CONFIRMED, finalState.getStatus());
        int finalHoldConfirmRows =
                outboxEventRepository.findByAggregateIdAndEventType(orderId, "HOLD_CONFIRM_REQUESTED").size();
        assertEquals(initialHoldConfirmRows, finalHoldConfirmRows);
    }
}
