package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionWinnerResolutionEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionWinnerResolutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Kafka Testcontainers saga of the auction winner settlement (US #8397, Task
 * #8418; decision D2) over a real broker. A test-scope fake Accounting
 * counterparty answers the winner's {@code HOLD_EXPIRY_EXTEND_REQUESTED},
 * {@code HOLD_CONFIRM_REQUESTED} and {@code ITEM_CONFIRMED}; the scenario is
 * chosen by a token in the winner's hold id and student id. Covers the full
 * flow (charge, deliver, release losers), a rejected charge, a failed credit
 * and duplicated answers redelivered with the same event id.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:winner_settlement_kafka;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "market.messaging.transport=kafka",
        "market.messaging.relay.interval-ms=200",
        "spring.kafka.consumer.auto-offset-reset=earliest"
})
@Import(AuctionWinnerSettlementKafkaSagaIntegrationTest.FakeCounterpartyConfig.class)
@DisplayName("US-8397 T8418: winner settlement over the Kafka transport")
class AuctionWinnerSettlementKafkaSagaIntegrationTest {

    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(30);

    @Container
    @ServiceConnection
    static final KafkaContainer KAFKA = new KafkaContainer(
            DockerImageName.parse("apache/kafka:3.7.0").asCompatibleSubstituteFor("confluentinc/cp-kafka"));

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Autowired private AuctionWinnerSettlementService settlement;
    @Autowired private ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryWriter retryWriter;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired private AuctionSettlementLedger ledger;
    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionWinnerResolutionRepository resolutions;
    @Autowired private AuctionSettlementStepRepository steps;
    @Autowired private OutboxEventRepository outbox;

    /**
     * Test-scope fake Accounting counterparty. The scenario token is the
     * second segment of the hold id ({@code hld-<TOKEN>-...}) for the hold
     * commands and of the student id ({@code usr-<TOKEN>}) for the item.
     */
    @TestConfiguration
    @ConditionalOnProperty(name = "market.messaging.transport", havingValue = "kafka")
    static class FakeCounterpartyConfig {

        @Bean
        FakeCounterparty fakeCounterparty(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
            return new FakeCounterparty(kafkaTemplate, objectMapper);
        }

        @Bean
        @Primary
        ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient bankHoldQueryClient() {
            return new MockBankHoldQueryClient();
        }
    }

    /** Fake Accounting: answers the winner commands according to the scenario token. */
    @Component
    static class FakeCounterparty {

        private final KafkaTemplate<String, String> kafkaTemplate;
        private final ObjectMapper objectMapper;
        private final java.util.Set<String> lostReplies = java.util.concurrent.ConcurrentHashMap.newKeySet();

        FakeCounterparty(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
            this.kafkaTemplate = kafkaTemplate;
            this.objectMapper = objectMapper;
        }

        @KafkaListener(topics = "${market.messaging.topics.accounting-holds-commands:accounting.events}",
                groupId = "fake-accounting-8418")
        void onHoldCommand(String message) throws Exception {
            var envelope = objectMapper.readTree(message);
            String eventId = envelope.get("event_id").asText();
            String eventType = envelope.get("event_type").asText();
            var payload = envelope.path("payload");
            if ("HOLD_EXPIRY_EXTEND_REQUESTED".equals(eventType)) {
                send(EventEnvelope.of("HOLDS_EXPIRY_EXTENDED", "accounting-service", new HoldsExpiryExtendedDto(
                        eventId, payload.path("order_id").asText(), List.of("hld-extended"))));
            } else if ("HOLD_CONFIRM_REQUESTED".equals(eventType)) {
                String holdId = payload.path("hold_id").asText();
                // Simulate Accounting committed the debit, but its first reply was lost.
                if (holdId.contains("-RETRY-") && lostReplies.add(eventId)) {
                    return;
                }
                if (holdId.contains("-REJECT-")) {
                    send(EventEnvelope.of("HOLD_REJECTED", "accounting-service", new HoldEventDto(eventId, holdId,
                            null, "HOLD_EXPIRED", "[FAKE] the hold expired", null)));
                } else {
                    EventEnvelope<HoldEventDto> confirmed = EventEnvelope.of("HOLD_CONFIRMED", "accounting-service",
                            new HoldEventDto(eventId, holdId, null, null, null, new BigDecimal("50.00")));
                    send(confirmed);
                    if (holdId.contains("-DUP-")) {
                        send(confirmed);
                    }
                }
            }
        }

        @KafkaListener(topics = "${market.messaging.topics.order-events:market.events}",
                groupId = "fake-accounting-market-8418")
        void onMarketEvent(String message) throws Exception {
            var envelope = objectMapper.readTree(message);
            if (!"ITEM_CONFIRMED".equals(envelope.path("event_type").asText())) {
                return;
            }
            var payload = envelope.path("payload");
            String student = payload.path("student_id").asText();
            String course = payload.path("course_id").asText();
            String orderId = payload.path("order_id").asText();
            if (student.contains("CREDITFAIL")) {
                EventEnvelope<ItemCreditFailedPayloadDto> failed = EventEnvelope.of("ITEM_CREDIT_FAILED",
                        "accounting-service", new ItemCreditFailedPayloadDto(
                                student, course, orderId, "INVENTORY_CAPACITY_EXCEEDED", "[FAKE] full"));
                send(failed);
                send(failed);
                return;
            }
            EventEnvelope<ItemCreditedPayloadDto> credited = EventEnvelope.of("ITEM_CREDITED", "accounting-service",
                    new ItemCreditedPayloadDto(student, course, "item-fake-" + UUID.randomUUID(),
                            payload.path("item_name").asText(), ItemType.SHIELD, orderId));
            send(credited);
            if (student.contains("DUP")) {
                send(credited);
            }
        }

        private void send(EventEnvelope<?> envelope) throws Exception {
            kafkaTemplate.send("accounting.events", "fake-student",
                    objectMapper.writeValueAsString(envelope.withOrganization(TestOrganizations.ORG_A)));
        }
    }

    @Test
    @DisplayName("charge, deliver and release the losers: the auction reaches RELEASING_LOSERS over Kafka")
    void winnerFlow_shouldReachReleasingLosers() {
        Evaluated evaluated = evaluated("OK");

        settlement.startSettlements();

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() ->
                assertThat(statusOf(evaluated)).isEqualTo(AuctionStatus.RELEASING_LOSERS));
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, evaluated).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
        assertThat(commands(evaluated, "HOLD_EXPIRY_EXTEND_REQUESTED")).hasSize(1);
        assertThat(commands(evaluated, "HOLD_CONFIRM_REQUESTED")).hasSize(1);
        assertThat(commands(evaluated, "ITEM_CONFIRMED")).hasSize(1);
        await().atMost(AWAIT_TIMEOUT).untilAsserted(() -> assertThat(
                commands(evaluated, "ITEM_CONFIRMED")).allSatisfy(row -> assertThat(row.isProcessed()).isTrue()));
    }

    @Test
    @DisplayName("a rejected charge ends in FAILED_SETTLEMENT and the item is never delivered")
    void rejectedCharge_shouldFailTheSettlementWithoutDelivering() {
        Evaluated evaluated = evaluated("REJECT");

        settlement.startSettlements();

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() ->
                assertThat(statusOf(evaluated)).isEqualTo(AuctionStatus.FAILED_SETTLEMENT));
        AuctionSettlementStepEntity charge = step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated);
        assertThat(charge.getStatus()).isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(charge.getLastError()).startsWith("HOLD_EXPIRED");
        assertThat(commands(evaluated, "ITEM_CONFIRMED")).isEmpty();
    }

    @Test
    @DisplayName("ITEM_CREDIT_FAILED ends in FAILED_SETTLEMENT with the charge kept confirmed")
    void creditFailed_shouldFailTheSettlement() {
        Evaluated evaluated = evaluated("CREDITFAIL");

        settlement.startSettlements();

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() ->
                assertThat(statusOf(evaluated)).isEqualTo(AuctionStatus.FAILED_SETTLEMENT));
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, evaluated).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.FAILED);
        assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, evaluated).getLastError())
                .isEqualTo("INVENTORY_CAPACITY_EXCEEDED");
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated).getStatus())
                .isEqualTo(AuctionSettlementStepStatus.CONFIRMED);
    }

    @Test
    @DisplayName("HOLD_CONFIRMED and ITEM_CREDITED redelivered with the same event id repeat no effect")
    void duplicatedAnswers_shouldRepeatNoEffect() {
        Evaluated evaluated = evaluated("DUP");

        settlement.startSettlements();

        await().atMost(AWAIT_TIMEOUT).untilAsserted(() ->
                assertThat(statusOf(evaluated)).isEqualTo(AuctionStatus.RELEASING_LOSERS));
        Long version = auctions.findById(evaluated.auctionId()).orElseThrow().getVersion();
        await().during(Duration.ofSeconds(2)).atMost(AWAIT_TIMEOUT).untilAsserted(() -> {
            assertThat(commands(evaluated, "ITEM_CONFIRMED")).hasSize(1);
            assertThat(step(AuctionSettlementStepType.ITEM_CREDIT, evaluated).getAttempts()).isEqualTo(1);
            assertThat(auctions.findById(evaluated.auctionId()).orElseThrow().getVersion()).isEqualTo(version);
        });
    }

    @Test
    void lostChargeReply_shouldSucceedAfterSameCommandReplay() {
        Evaluated evaluated = evaluated("RETRY");
        settlement.startSettlements();
        await().atMost(AWAIT_TIMEOUT).untilAsserted(() ->
                assertThat(commands(evaluated, "HOLD_CONFIRM_REQUESTED")).hasSize(1));
        AuctionSettlementStepEntity charge = step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated);
        UUID commandId = charge.getCommandEventId();
        await().atMost(AWAIT_TIMEOUT).untilAsserted(() ->
                assertThat(outbox.findById(commandId).orElseThrow().isProcessed()).isTrue());
        jdbc.update("update auction_settlement_steps set next_attempt_at = ? where id = ?",
                LocalDateTime.now().minusMinutes(1), charge.getId());
        retryWriter.retry(TestOrganizations.ORG_A, charge.getId());
        await().atMost(AWAIT_TIMEOUT).untilAsserted(() ->
                assertThat(statusOf(evaluated)).isEqualTo(AuctionStatus.RELEASING_LOSERS));
        assertThat(commands(evaluated, "HOLD_CONFIRM_REQUESTED")).hasSize(2);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated).getCommandEventId()).isEqualTo(commandId);
        assertThat(step(AuctionSettlementStepType.LEDGER_CONFIRM, evaluated).getAttempts()).isEqualTo(2);
        assertThat(commands(evaluated, "ITEM_CONFIRMED")).hasSize(1);
    }

    private AuctionStatus statusOf(Evaluated evaluated) {
        return auctions.findById(evaluated.auctionId()).orElseThrow().getStatus();
    }

    private AuctionSettlementStepEntity step(AuctionSettlementStepType type, Evaluated evaluated) {
        return steps.findByOrganizationIdAndStepTypeAndBidId(TestOrganizations.ORG_A, type, evaluated.winner()).orElseThrow();
    }

    private List<OutboxEventEntity> commands(Evaluated evaluated, String eventType) {
        return outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType()))
                .filter(row -> eventType.equals(row.getEventType()))
                .filter(row -> evaluated.winner().equals(row.getAggregateId()))
                .toList();
    }

    /**
     * Creates an auction already closed and evaluated: a winner and one loser
     * with their own holds, the winner stored and the settlement registered.
     * The token selects the fake counterparty's behaviour.
     */
    private Evaluated evaluated(String token) {
        String course = "T8418K_" + UUID.randomUUID().toString().substring(0, 8);
        LocalDateTime end = LocalDateTime.now().minusHours(1);
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(course);
        auction.setCreatedBy("PROF_8418");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("t8418-shield")
                .itemType(ItemType.SHIELD).itemName("Professor shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(end.minusHours(1));
        auction.setEndsAt(end);
        AuctionEntity saved = auctions.saveAndFlush(auction);
        Long winner = bid(saved, "usr-" + token, "hld-" + token + "-" + UUID.randomUUID(), "50.00");
        Long loser = bid(saved, "usr-loser", "hld-LOSER-" + UUID.randomUUID(), "40.00");
        resolutions.saveAndFlush(AuctionWinnerResolutionEntity.direct(TestOrganizations.ORG_A, saved.getId(), winner, new BigDecimal("50.00"),
                end.plusSeconds(10)));
        ledger.registerSettlement(TestOrganizations.ORG_A, saved.getId(), List.of(loser));
        saved.closeForWinnerEvaluation(end.plusSeconds(10));
        saved.recordWinner(winner, new BigDecimal("50.00"));
        auctions.saveAndFlush(saved);
        return new Evaluated(saved.getId(), winner);
    }

    private Long bid(AuctionEntity auction, String studentId, String holdId, String amount) {
        AuctionBidEntity bid = AuctionBidEntity.place(auction, studentId, new BigDecimal(amount));
        bid.setHoldId(holdId);
        bid.setStatus(AuctionBidStatus.ACTIVE);
        return bids.saveAndFlush(bid).getId();
    }

    /**
     * Auction under test.
     * @param auctionId auction identifier
     * @param winner winning bid
     */
    private record Evaluated(UUID auctionId, Long winner) {
    }
}
