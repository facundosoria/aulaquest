package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.AuctionNoticeEntity;
import ar.edu.utn.frc.tup.p4.listeners.AuctionBidHoldEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionNoticeRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionNoticePublisherImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.annotation.KafkaListener;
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
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * US-8395 / Task-11471 measured on PostgreSQL (Flyway, so {@code V27} is
 * validated) and Kafka with the production outbox relay: the time from the
 * Accounting answer that confirms a new leader to the {@code AUCTION_OUTBID}
 * envelope read from {@code market.events}, keyed by the course. Accounting
 * is replaced by calling the bid port with the answer; everything after it is
 * production code. The relay polls every 500 ms, the value this measurement
 * documents for {@code MARKET_MESSAGING_RELAY_INTERVAL_MS}.
 */
@SpringBootTest(properties = {
        "market.messaging.transport=kafka",
        "market.messaging.relay.interval-ms=500",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "spring.jpa.show-sql=false"
})
@Testcontainers(disabledWithoutDocker = true)
@Import(AuctionOutbidNoticeLatencyKafkaPostgresTest.NoticeConsumerConfig.class)
class AuctionOutbidNoticeLatencyKafkaPostgresTest {

    private static final int SAMPLES = 15;
    private static final String FINGERPRINT = "b".repeat(64);

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.7.0");

    @Autowired private AuctionRepository auctions;
    @Autowired private AuctionBidRepository bids;
    @Autowired private AuctionBidAttemptRepository attempts;
    @Autowired private AuctionNoticeRepository notices;
    @Autowired private AuctionBidHoldEventHandler holdHandler;
    @Autowired private NoticeConsumer consumer;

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
    void leaderChange_isReadFromMarketEventsWithinTwoSeconds() throws Exception {
        long[] latencies = new long[SAMPLES];
        // Sample 0 warms up the consumer's partition assignment and is left out of the statistics.
        for (int i = 0; i <= SAMPLES; i++) {
            AuctionEntity auction = openAuction(i);
            confirmedLeader(auction);
            AuctionBidEntity challenger = pendingChallenger(auction);

            long started = System.nanoTime();
            holdHandler.applyHoldResult(challenger.getId(), new BankHoldResultDto.Granted("corr-" + i,
                    "hld-challenger-" + i, Instant.now().plusSeconds(3600)));
            AuctionNoticeEntity notice = notices.findAll().stream()
                    .filter(row -> auction.getId().equals(row.getAuctionId())
                            && row.getEventType() == AuctionNoticeType.AUCTION_OUTBID)
                    .findFirst().orElseThrow();
            String eventId = notice.getEventId().toString();
            await().pollInterval(Duration.ofMillis(5)).atMost(Duration.ofSeconds(5))
                    .until(() -> consumer.received.containsKey(eventId));
            Received received = consumer.received.get(eventId);
            if (i > 0) {
                latencies[i - 1] = Duration.ofNanos(received.nanos() - started).toMillis();
            }

            assertThat(received.key()).isEqualTo(auction.getCourseId());
            assertThat(received.envelope().path("event_type").asText()).isEqualTo("AUCTION_OUTBID");
            assertThat(notice.getEventId()).isEqualTo(AuctionNoticePublisherImpl.eventIdOf(notice.getDedupeKey()));
            assertThat(received.envelope().path("payload").path("recipient_user_ids").get(0).asText())
                    .isEqualTo("usr-leader-" + i);
        }
        long[] sorted = Arrays.stream(latencies).sorted().toArray();
        long p50 = sorted[SAMPLES / 2];
        long p95 = sorted[(int) Math.ceil(SAMPLES * 0.95) - 1];
        long max = sorted[SAMPLES - 1];
        String evidence = "transport=kafka db=postgres relay_interval_ms=500 warmup=1 samples=" + SAMPLES
                + " p50_ms=" + p50 + " p95_ms=" + p95 + " max_ms=" + max
                + " all_ms=" + Arrays.toString(latencies);
        Files.writeString(Path.of("target", "auction-outbid-latency-kafka.txt"), evidence + System.lineSeparator());
        System.out.println("AUCTION_OUTBID_LATENCY " + evidence);
        assertThat(max).isLessThan(2000);
    }

    private AuctionEntity openAuction(int sample) {
        LocalDateTime now = LocalDateTime.now();
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A);
        auction.setCourseId("LATENCY_" + sample + "_" + UUID.randomUUID().toString().substring(0, 8));
        auction.setCreatedBy("prof-latency");
        auction.setMode(AuctionMode.VISIBLE);
        auction.setStatus(AuctionStatus.OPEN);
        auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("latency-shield")
                .itemType(ItemType.SHIELD).itemName("Latency shield").charges(2)
                .applicableChallenges(ChallengeApplicability.ALL).usableInExams(true).build());
        auction.setStartsAt(now.minusMinutes(5));
        auction.setEndsAt(now.plusHours(2));
        auction.setDurationMinutes(125);
        auction.setFinalPhaseMinutes(0);
        auction.setBaseAmount(new BigDecimal("100.00"));
        auction.setMinIncrement(BigDecimal.ONE);
        return auctions.saveAndFlush(auction);
    }

    private void confirmedLeader(AuctionEntity auction) {
        int sample = Integer.parseInt(auction.getCourseId().split("_")[1]);
        AuctionBidEntity leader = AuctionBidEntity.place(auction, "usr-leader-" + sample, new BigDecimal("150.00"));
        leader.setHoldId("hld-leader-" + UUID.randomUUID());
        leader.setStatus(AuctionBidStatus.ACTIVE);
        bids.saveAndFlush(leader);
    }

    private AuctionBidEntity pendingChallenger(AuctionEntity auction) {
        String student = "usr-challenger-" + auction.getCourseId();
        AuctionBidEntity bid = bids.saveAndFlush(AuctionBidEntity.place(auction, student, new BigDecimal("180.00")));
        attempts.saveAndFlush(AuctionBidAttemptEntity.pending(auction.getOrganizationId(), auction.getId(), student, new BigDecimal("180.00"),
                "latency-" + auction.getId(), FINGERPRINT));
        return bid;
    }

    /** What the consumer read, with the moment it read it. */
    record Received(String key, JsonNode envelope, long nanos) {
    }

    /** Registers the market.events reader of the measurement. */
    @TestConfiguration
    static class NoticeConsumerConfig {
        @Bean
        NoticeConsumer noticeConsumer(ObjectMapper mapper) {
            return new NoticeConsumer(mapper);
        }
    }

    /** Stands in for Notificaciones: reads every auction notice from market.events. */
    static class NoticeConsumer {
        private final ObjectMapper mapper;
        private final Map<String, Received> received = new ConcurrentHashMap<>();

        NoticeConsumer(ObjectMapper objectMapper) {
            mapper = objectMapper;
        }

        @KafkaListener(topics = "${market.messaging.topics.market-events:market.events}",
                groupId = "fake-notifications-auction-latency")
        void onEvent(ConsumerRecord<String, String> event) throws Exception {
            long now = System.nanoTime();
            JsonNode envelope = mapper.readTree(event.value());
            if (List.of("AUCTION_OUTBID").contains(envelope.path("event_type").asText())) {
                received.putIfAbsent(envelope.path("event_id").asText(), new Received(event.key(), envelope, now));
            }
        }
    }
}
