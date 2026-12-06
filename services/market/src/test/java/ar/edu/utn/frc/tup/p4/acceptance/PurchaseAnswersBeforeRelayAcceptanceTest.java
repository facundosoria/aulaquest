package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayCourseLifeParametersClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditedEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.PurchaseOrderService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * GitHub #358 / Task #14240: Accounting answers the direct purchase before Mercado's relay marks the command as sent,
 * and later replays the same answers.
 *
 * <p>{@code market.messaging.transport=outbox-only} matches neither {@code mock} nor {@code kafka}: no mock client,
 * no loopback, no relay and no Kafka bean is loaded. The real outbox clients write the commands and nothing ever sends
 * them, so every command row keeps {@code processed_at} null while the answers are handled.</p>
 */
@SpringBootTest
@TestPropertySource(properties = "market.messaging.transport=outbox-only")
@Import(PurchaseAnswersBeforeRelayAcceptanceTest.OutboxOnlyConfig.class)
@DisplayName("GitHub #358 / Task #14240: purchase answers that arrive before the relay marks the command")
class PurchaseAnswersBeforeRelayAcceptanceTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String ACCOUNTING = "accounting-service";
    private static final String HOLD_ID = "hld-t14240";

    @TestConfiguration
    static class OutboxOnlyConfig {

        @Bean
        BankHoldQueryClient bankHoldQueryClient() {
            return new MockBankHoldQueryClient();
        }
    }

    @Autowired
    private PurchaseOrderService purchaseOrderService;

    @Autowired
    private AccountingHoldEventHandler holdHandler;

    @Autowired
    private AccountingItemCreditedEventHandler itemCreditedHandler;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @MockitoBean
    private GatewayCourseLifeParametersClient courseLifeParametersClient;

    @BeforeEach
    void stubCourses() {
        CourseCohortClientStub.install(courseCohortClient);
        when(courseLifeParametersClient.getMaxLives(anyString())).thenReturn(3);
    }

    @Test
    @DisplayName("CA 3.1: the three answers confirm the purchase while every command row is still unsent")
    void answersBeforeTheRelay_should_confirmThePurchase() throws Exception {
        Long orderId = createOrder("usr-student-t14240-before");

        Answers answers = answerUntilConfirmed(orderId);

        assertThat(answers.holdCreated().eventId()).isNotNull();
        assertThat(status(orderId)).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(commandRows(orderId)).isNotEmpty().allSatisfy(PurchaseAnswersBeforeRelayAcceptanceTest::unsent);
    }

    @Test
    @DisplayName("CA 3.2: replaying the three answers with the same event_id changes nothing")
    void replayedAnswers_should_changeNothing() throws Exception {
        Long orderId = createOrder("usr-student-t14240-replay");
        Answers answers = answerUntilConfirmed(orderId);
        List<UUID> rowsBefore = rowIds(orderId);
        long processedBefore = processedEventRepository.count();

        holdHandler.handle(answers.holdCreated());
        itemCreditedHandler.handle(answers.itemCredited());
        holdHandler.handle(answers.holdConfirmed());

        assertThat(status(orderId)).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(rowIds(orderId)).containsExactlyInAnyOrderElementsOf(rowsBefore);
        assertThat(processedEventRepository.count()).isEqualTo(processedBefore);
    }

    /**
     * Drives the order from {@code HOLD_REQUESTED} to {@code CONFIRMED}, feeding each answer straight into the handler
     * the Kafka listener calls, and checks that each command is still unsent when its answer arrives.
     */
    private Answers answerUntilConfirmed(Long orderId) throws Exception {
        assertThat(status(orderId)).isEqualTo(OrderStatus.HOLD_REQUESTED);
        OutboxEventEntity holdCommand = unsentSingle(orderId, "HOLD_CREATE_REQUESTED");

        EventEnvelope<HoldEventDto> holdCreated = envelope("HOLD_CREATED", new HoldEventDto(
                holdCommand.getId().toString(), HOLD_ID, Instant.now().plusSeconds(300), null, null, null));
        holdHandler.handle(holdCreated);

        assertThat(status(orderId)).isEqualTo(OrderStatus.ITEM_PROVISION_REQUESTED);
        assertThat(unsent(holdCommand.getId())).isTrue();
        JsonNode item = objectMapper.readTree(unsentSingle(orderId, "ITEM_CONFIRMED").getPayload()).path("payload");

        EventEnvelope<ItemCreditedPayloadDto> itemCredited = EventEnvelope.of("ITEM_CREDITED", ACCOUNTING,
                new ItemCreditedPayloadDto(item.path("student_id").asText(), item.path("course_id").asText(),
                        "inst-t14240-" + orderId, item.path("item_name").asText(),
                        ItemType.valueOf(item.path("item_type").asText()), item.path("order_id").asText()))
                .withOrganization(TestOrganizations.ORG_A);
        itemCreditedHandler.handle(itemCredited);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(status(orderId)).isEqualTo(OrderStatus.ITEM_PROVISIONED);
            assertThat(order(orderId).isMembershipCheckPending()).isFalse();
            unsentSingle(orderId, "HOLD_CONFIRM_REQUESTED");
        });
        OutboxEventEntity confirmCommand = unsentSingle(orderId, "HOLD_CONFIRM_REQUESTED");

        EventEnvelope<HoldEventDto> holdConfirmed = envelope("HOLD_CONFIRMED", new HoldEventDto(
                confirmCommand.getId().toString(), HOLD_ID, null, null, null, order(orderId).getAppliedPrice()));
        holdHandler.handle(holdConfirmed);

        return new Answers(holdCreated, itemCredited, holdConfirmed);
    }

    private Long createOrder(String studentId) {
        Long offerId = offerRepository.save(CourseCatalogOfferEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-t14240")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(350)
                .charges(3)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .active(true)
                .deleted(false)
                .build()).getId();
        PurchaseOrderRequestDto request = PurchaseOrderRequestDto.builder()
                .offerId(offerId)
                .idempotencyKey("idemp-t14240-" + studentId + "-" + System.nanoTime())
                .build();
        return Long.valueOf(purchaseOrderService
                .createOrder(TestOrganizations.ORG_A, COURSE_ID, studentId, request).getOrderId());
    }

    private static EventEnvelope<HoldEventDto> envelope(String eventType, HoldEventDto payload) {
        return EventEnvelope.of(eventType, ACCOUNTING, payload).withOrganization(TestOrganizations.ORG_A);
    }

    private OrderEntity order(Long orderId) {
        return orderRepository.findById(orderId).orElseThrow();
    }

    private OrderStatus status(Long orderId) {
        return order(orderId).getStatus();
    }

    private List<OutboxEventEntity> rows(Long orderId) {
        return outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_ORDER.equals(row.getAggregateType())
                        && orderId.equals(row.getAggregateId()))
                .toList();
    }

    private List<UUID> rowIds(Long orderId) {
        return rows(orderId).stream().map(OutboxEventEntity::getId).toList();
    }

    private List<OutboxEventEntity> commandRows(Long orderId) {
        List<String> commands = List.of("HOLD_CREATE_REQUESTED", "ITEM_CONFIRMED", "HOLD_CONFIRM_REQUESTED");
        return rows(orderId).stream().filter(row -> commands.contains(row.getEventType())).toList();
    }

    private OutboxEventEntity unsentSingle(Long orderId, String eventType) {
        List<OutboxEventEntity> matching = rows(orderId).stream()
                .filter(row -> eventType.equals(row.getEventType()))
                .toList();
        assertThat(matching).as("%s rows of order %s", eventType, orderId).hasSize(1);
        unsent(matching.get(0));
        return matching.get(0);
    }

    private boolean unsent(UUID rowId) {
        OutboxEventEntity row = outboxEventRepository.findById(rowId).orElseThrow();
        return !row.isProcessed() && row.getProcessedAt() == null;
    }

    private static void unsent(OutboxEventEntity row) {
        assertThat(row.isProcessed()).as("%s processed", row.getEventType()).isFalse();
        assertThat(row.getProcessedAt()).as("%s processed_at", row.getEventType()).isNull();
    }

    private record Answers(EventEnvelope<HoldEventDto> holdCreated,
                           EventEnvelope<ItemCreditedPayloadDto> itemCredited,
                           EventEnvelope<HoldEventDto> holdConfirmed) {
    }
}
