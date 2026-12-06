package ar.edu.utn.frc.tup.p4.shared.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Verifies the gated listener against PostgreSQL and an isolated embedded broker. */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(properties = {
    "app.outbox.publisher-enabled=false",
    "app.kafka.consumer.practical-group-id=practical-content-postgres-test",
    "spring.kafka.consumer.auto-offset-reset=earliest",
    "spring.jpa.show-sql=false"
})
@EmbeddedKafka(partitions = 1, topics = {"challenges.events", "challenges.events.DLT"},
        bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class PracticalContentKafkaIntegrationTest {

    private static final String TOPIC = "challenges.events";
    private static final String DLT = TOPIC + ".DLT";
    private static final String CONTENT_ID = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(PracticalContentKafkaIntegrationTest.class);
    @MockitoBean
    private JwksRefreshJob jwks;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @Autowired
    private ChallengeRepository challengeRepository;

    @Autowired
    private PracticalContentReceiptRepository receiptRepository;

    @Autowired
    private ChallengeVersionRepository versionRepository;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private KafkaListenerEndpointRegistry listenerRegistry;

    @Autowired
    private EmbeddedKafkaBroker embeddedKafka;

    @Test
    void storesReceiptAndPublishesChallengeWithoutUsingContentId() throws Exception {
        UUID challengeId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        draftChallenge(challengeId);
        String message = contentEvent(eventId, challengeId,
                ",\"organization_id\":\"" + TestOrganizations.TEST_ORGANIZATION_ID + "\"");

        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("practical-content"), 1);
        kafkaTemplate.send(TOPIC, challengeId.toString(), "{\"producer\":\"other-service\"}").get();
        kafkaTemplate.send(TOPIC, challengeId.toString(), message).get();

        // Receipt confirmation and publication commit in separate transactions.
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(receiptRepository.findById(challengeId)).hasValueSatisfying(receipt ->
                    assertThat(receipt.getEventId()).isEqualTo(eventId));
            assertThat(challengeRepository.findById(challengeId).orElseThrow().getStatus())
                    .isEqualTo(ChallengeStatus.PUBLISHED);
            assertThat(versionRepository.findByChallengeIdAndVersionNumber(challengeId, 1).orElseThrow()
                    .getContentReference()).isEqualTo(challengeId.toString()).isNotEqualTo(CONTENT_ID);
        });
    }

    @Test
    void parksAnEventWithoutOrganizationInTheDltAndNeverPublishes() throws Exception {
        UUID challengeId = UUID.randomUUID();
        draftChallenge(challengeId);
        String message = contentEvent(UUID.randomUUID(), challengeId, "");

        try (Consumer<String, String> dlt = dltConsumer()) {
            embeddedKafka.consumeFromAnEmbeddedTopic(dlt, DLT);
            ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("practical-content"), 1);
            kafkaTemplate.send(TOPIC, challengeId.toString(), message).get();

            ConsumerRecord<String, String> parked = KafkaTestUtils.getSingleRecord(dlt, DLT, Duration.ofSeconds(20));
            assertThat(parked.key()).isEqualTo(challengeId.toString());
            assertThat(parked.value()).contains(challengeId.toString()).doesNotContain("organization_id");
        }
        assertThat(receiptRepository.findById(challengeId)).isEmpty();
        assertThat(challengeRepository.findById(challengeId).orElseThrow().getStatus())
                .isEqualTo(ChallengeStatus.DRAFT);
    }

    @Test
    void malformedChallengeMessageIsParkedVerbatimAndTheNextEventStillCommits() throws Exception {
        UUID challengeId = UUID.randomUUID();
        draftChallenge(challengeId);
        String malformed = "{broken-challenge-json";
        try (Consumer<String, String> dlt = dltConsumer()) {
            embeddedKafka.consumeFromAnEmbeddedTopic(dlt, true, DLT);
            ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("practical-content"), 1);
            kafkaTemplate.send(TOPIC, challengeId.toString(), malformed).get();
            kafkaTemplate.send(TOPIC, challengeId.toString(), contentEvent(UUID.randomUUID(), challengeId,
                    ",\"organization_id\":\"" + TestOrganizations.TEST_ORGANIZATION_ID + "\"" )).get();
            ConsumerRecord<String, String> parked = KafkaTestUtils.getSingleRecord(dlt, DLT, Duration.ofSeconds(20));
            assertThat(parked.value()).isEqualTo(malformed);
            assertThat(parked.headers().lastHeader("kafka_dlt-exception-message")).isNotNull();
        }
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(challengeRepository.findById(challengeId).orElseThrow().getStatus())
                        .isEqualTo(ChallengeStatus.PUBLISHED));
    }

    private void draftChallenge(UUID challengeId) {
        UUID authorId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challengeRepository.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.DRAFT)
                .currentVersion(1)
                .createdBy(authorId)
                .createdAt(now)
                .build());
        versionRepository.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID()).challengeId(challengeId).versionNumber(1)
                .title("Practical").difficulty(ChallengeDifficulty.BASIC)
                .retries(0).approvalThreshold(60).mandatory(true).changedFields(Set.of())
                .createdBy(authorId).createdAt(now).build());
    }

    /** A PRACTICAL_CONTENT_PERSISTED envelope; {@code organization} is the JSON member, or empty without it. */
    private static String contentEvent(UUID eventId, UUID challengeId, String organization) {
        return "{\"event_id\":\"" + eventId
                + "\",\"event_type\":\"PRACTICAL_CONTENT_PERSISTED\",\"event_version\":1,"
                + "\"timestamp\":\"2026-09-26T12:00:00Z\",\"producer\":\"practical-challenge-service\""
                + organization + ",\"payload\":{\"challenge_id\":\"" + challengeId
                + "\",\"content_id\":\"" + CONTENT_ID + "\"}}";
    }

    private Consumer<String, String> dltConsumer() {
        Map<String, Object> properties = KafkaTestUtils.consumerProps(embeddedKafka, "practical-content-dlt-reader", false);
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        return new DefaultKafkaConsumerFactory<>(properties, new StringDeserializer(), new StringDeserializer())
                .createConsumer();
    }
}
