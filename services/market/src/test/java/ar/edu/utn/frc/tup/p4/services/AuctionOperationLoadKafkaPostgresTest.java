package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionNoticeEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionNoticeRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Measured full closure of fifty funded bidders through PostgreSQL and Kafka.
 * The production outbox relay and listeners run unchanged. The test counterparty
 * replaces Accounting only; bids are seeded as already funded to isolate closure.
 */
@SpringBootTest(properties = {
        "market.messaging.transport=kafka",
        "market.messaging.relay.interval-ms=100",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "spring.jpa.show-sql=false"
})
@Testcontainers(disabledWithoutDocker = true)
@Import({AuctionWinnerSettlementKafkaSagaIntegrationTest.FakeCounterpartyConfig.class,
        AuctionOperationLoadKafkaPostgresTest.ReleaseConfig.class})
class AuctionOperationLoadKafkaPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.7.0");

    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionSettlementStepRepository steps;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private AuctionClosureService closure;
    @Autowired private AuctionWinnerEvaluationService evaluation;
    @Autowired private AuctionWinnerSettlementService settlement;
    @Autowired private AuctionLoserReleaseService releases;
    @Autowired private AuctionSettlementLedger ledger;
    @Autowired private AuctionNoticeDispatchService noticeDispatch;
    @Autowired private AuctionNoticeRepository notices;

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    @Test
    void fiftyBidders_shouldResolveEveryStepWithinTwoMinutes_withoutUnresolvedReleases() throws Exception {
        AuctionEntity auction = fundedAuction();
        LocalDateTime startedAt = LocalDateTime.now();
        long started = System.nanoTime();
        closure.closeExpiredAuctions();
        evaluation.evaluateWinners();
        settlement.startSettlements();

        await().pollInterval(Duration.ofMillis(100)).atMost(Duration.ofSeconds(120)).untilAsserted(() -> {
            releases.dispatchDueReleases();
            assertThat(ledger.allResolved(ORG_A, auction.getId())).isTrue();
        });
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        assertThat(elapsed).isLessThan(120_000);
        // RELEASING_LOSERS -> CLOSED is the retry/closing contract of Task #8419, not in this branch yet:
        // once it lands the status is CLOSED, until then it stays RELEASING_LOSERS with everything resolved.
        AuctionStatus finalStatus = auctions.findById(auction.getId()).orElseThrow().getStatus();
        assertThat(finalStatus).isIn(AuctionStatus.RELEASING_LOSERS, AuctionStatus.CLOSED);
        // Task-11471: once CLOSED with every step confirmed, the sweep announces the result exactly once.
        if (finalStatus == AuctionStatus.CLOSED) {
            noticeDispatch.announceTerminalAuctions();
            noticeDispatch.announceTerminalAuctions();
            List<AuctionNoticeEntity> closedNotices = notices.findAll().stream()
                    .filter(row -> auction.getId().equals(row.getAuctionId())
                            && row.getEventType() == AuctionNoticeType.AUCTION_CLOSED).toList();
            assertThat(closedNotices).hasSize(1);
            assertThat(outbox.findById(closedNotices.get(0).getEventId()).orElseThrow().getPayload())
                    .contains("\"outcome\":\"SOLD\"");
        }
        assertThat(ledger.allResolved(ORG_A, auction.getId())).isTrue();
        assertThat(ledger.findUnresolved(ORG_A, auction.getId())).isEmpty();
        assertThat(steps.findAll().stream().filter(row -> auction.getId().equals(row.getAuctionId())).toList())
                .hasSize(51).allSatisfy(row -> assertThat(row.getStatus())
                        .isEqualTo(AuctionSettlementStepStatus.CONFIRMED));
        List<Long> bidIds = bids.findAll().stream().filter(row -> auction.getId().equals(row.getAuctionId()))
                .map(AuctionBidEntity::getId).toList();
        List<OutboxEventEntity> commands = outbox.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_AUCTION_BID.equals(row.getAggregateType()))
                .filter(row -> bidIds.contains(row.getAggregateId())).toList();
        assertThat(commands.stream().filter(row -> "HOLD_CONFIRM_REQUESTED".equals(row.getEventType())))
                .hasSize(1);
        assertThat(commands.stream().filter(row -> "ITEM_CONFIRMED".equals(row.getEventType()))).hasSize(1);
        assertThat(commands.stream().filter(row -> "HOLD_RELEASE_REQUESTED".equals(row.getEventType())))
                .hasSize(49);
        var settled = steps.findByOrganizationIdAndAuctionIdOrderByIdAsc(ORG_A, auction.getId());
        long chargeMs = settled.stream().filter(row -> row.getStepType().name().equals("LEDGER_CONFIRM"))
                .mapToLong(row -> Duration.between(startedAt, row.getUpdatedAt()).toMillis()).max().orElseThrow();
        long creditMs = settled.stream().filter(row -> row.getStepType().name().equals("ITEM_CREDIT"))
                .mapToLong(row -> Duration.between(startedAt, row.getUpdatedAt()).toMillis()).max().orElseThrow();
        long lastReleaseMs = settled.stream().filter(row -> row.getStepType().name().equals("LOSER_RELEASE"))
                .mapToLong(row -> Duration.between(startedAt, row.getUpdatedAt()).toMillis()).max().orElseThrow();
        String result = "bidders=50 winner_charges=1 item_credits=1 loser_releases=49 confirmed_steps=51"
                + " unresolved_steps=0 status=" + finalStatus + " closing_ms=" + elapsed + " charge_ms=" + chargeMs
                + " credit_ms=" + creditMs + " last_release_ms=" + lastReleaseMs;
        Files.writeString(Path.of("target", "auction-operation-load.txt"), result + System.lineSeparator());
        System.out.println("AUCTION_LOAD_EVIDENCE " + result);
    }

    private AuctionEntity fundedAuction() {
        LocalDateTime end = LocalDateTime.now().minusSeconds(1);
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(ORG_A);
        auction.setCourseId("LOAD_" + UUID.randomUUID().toString().substring(0, 8));
        auction.setCreatedBy("PROF_LOAD");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.DRAFT);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("load-shield")
                .itemType(ItemType.SHIELD).itemName("Load shield").charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.transitionTo(AuctionStatus.OPEN);
        auction.setStartsAt(end.minusHours(1));
        auction.setEndsAt(end);
        AuctionEntity saved = auctions.saveAndFlush(auction);
        for (int i = 0; i < 50; i++) {
            AuctionBidEntity bid = AuctionBidEntity.place(saved, "usr-LOAD-" + i, BigDecimal.valueOf(100 + i));
            bid.setHoldId("hld-LOAD-" + UUID.randomUUID());
            bid.setStatus(AuctionBidStatus.ACTIVE);
            bids.saveAndFlush(bid);
        }
        return saved;
    }

    /** Adds the loser release responses to the existing winner Accounting fake. */
    @TestConfiguration
    static class ReleaseConfig {
        @Bean
        ReleaseCounterparty releaseCounterparty(KafkaTemplate<String, String> kafka, ObjectMapper mapper) {
            return new ReleaseCounterparty(kafka, mapper);
        }
    }

    /** Answers release commands through Kafka, keeping production ingress intact. */
    static class ReleaseCounterparty {
        private final KafkaTemplate<String, String> kafka;
        private final ObjectMapper mapper;

        ReleaseCounterparty(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
            kafka = kafkaTemplate;
            mapper = objectMapper;
        }

        @KafkaListener(topics = "${market.messaging.topics.accounting-holds-commands:accounting.events}",
                groupId = "fake-accounting-load-releases")
        void onCommand(String message) throws Exception {
            var envelope = mapper.readTree(message);
            if ("HOLD_RELEASE_REQUESTED".equals(envelope.path("event_type").asText())) {
                var answer = EventEnvelope.of("HOLD_RELEASED", "accounting-service", new HoldEventDto(
                        envelope.path("event_id").asText(), envelope.path("payload").path("hold_id").asText(),
                        null, null, null, null));
                // Tenant consumers reject an envelope without organization_id (MissingOrganizationEventException).
                kafka.send("accounting.events", "load-accounting",
                        mapper.writeValueAsString(answer.withOrganization(ORG_A)));
            }
        }
    }
}
