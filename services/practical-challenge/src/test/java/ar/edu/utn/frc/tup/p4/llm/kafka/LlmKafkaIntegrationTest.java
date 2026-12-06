package ar.edu.utn.frc.tup.p4.llm.kafka;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.LlmCorrectionStatus;
import ar.edu.utn.frc.tup.p4.llm.outbox.LlmOutboxDispatcher;
import ar.edu.utn.frc.tup.p4.llm.outbox.LlmOutboxRepository;
import ar.edu.utn.frc.tup.p4.llm.outbox.LlmOutboxStatus;
import ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryStore;
import ar.edu.utn.frc.tup.p4.llm.score.LlmScoreUpdate;
import ar.edu.utn.frc.tup.p4.llm.score.LlmEffectiveResultReader;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorTranscriptService;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.Metric;
import org.apache.kafka.common.MetricName;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * End-to-end verification of the llm.events contract against an embedded broker.
 */
@SpringBootTest(properties = {
        "app.llm.kafka.enabled=true",
        "app.llm.kafka.topic=llm.events",
        "app.llm.kafka.group-id=tema-05-practice-service-group",
        "app.llm.kafka.producer=tema-05-practice-service",
        "app.llm.kafka.outbox-interval=60s",
        "app.llm.kafka.dead-letter-topic=llm.events.DLT",
        "spring.datasource.url=jdbc:h2:mem:llm-kafka;DB_CLOSE_ON_EXIT=FALSE",
        "spring.kafka.bootstrap-servers=${app.test.llm.kafka.bootstrap-servers}"
})
@EmbeddedKafka(bootstrapServersProperty = "app.test.llm.kafka.bootstrap-servers", partitions = 1,
        topics = {"llm.events", "llm.events.DLT", "Product-Domains"})
@DirtiesContext
class LlmKafkaIntegrationTest {

    @AfterAll
    static void clearsEmbeddedKafkaProperties() {
        System.clearProperty("spring.embedded.kafka.brokers");
        System.clearProperty("app.test.llm.kafka.bootstrap-servers");
    }

    private static final String TOPIC = "llm.events";
    private static final String DEAD_LETTER_TOPIC = "llm.events.DLT";
    private static final String LEARNER_ID = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String CONVERSATION_ID = "349f7278-563e-45e6-8013-60158b129a65";
    private static final Duration PATIENCE = Duration.ofSeconds(30);
    /** Budget of the ATTEMPT_CLOSED await: the outbox send timeout plus broker bootstrap slack. */
    private static final Duration ATTEMPT_CLOSED_PATIENCE = Duration.ofSeconds(45);
    /** Producer metrics reported when the ATTEMPT_CLOSED await times out. */
    private static final List<String> PRODUCER_STATE_METRICS =
            List.of("connection-count", "metadata-age", "record-error-rate");

    @Autowired
    private EmbeddedKafkaBroker embeddedKafka;

    @Autowired
    @Qualifier(LlmKafkaConfiguration.TEMPLATE_BEAN)
    private KafkaTemplate<String, String> llmKafkaTemplate;

    @Autowired
    private List<KafkaTemplate<?, ?>> kafkaTemplates;

    @Autowired
    private TutorTranscriptService transcriptService;

    @Autowired
    private AttemptFreezeService attemptFreezeService;

    @Autowired
    private LlmOutboxDispatcher outboxDispatcher;

    @Autowired
    private LlmOutboxRepository outboxRepository;

    @Autowired
    private LlmCorrectionJpaRepository correctionRepository;

    @Autowired
    private LlmEffectiveResultReader effectiveResults;

    @Autowired
    private LanguageJpaRepository languageRepository;

    @Autowired
    private ProfileJpaRepository profileRepository;

    @Autowired
    private ChallengeTypeJpaRepository challengeTypeRepository;

    @Autowired
    private PracticalChallengeJpaRepository challengeRepository;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private MotorDeliveryStore scoreForwarder;

    private AttemptFixture fixture;
    private Consumer<String, String> testConsumer;

    @BeforeEach
    void setUp() {
        fixture = new AttemptFixture(languageRepository, profileRepository,
                challengeTypeRepository, challengeRepository, attemptRepository);
        Map<String, Object> props = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, embeddedKafka.getBrokersAsString(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-verifier-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        testConsumer = new DefaultKafkaConsumerFactory<>(
                props, new StringDeserializer(), new StringDeserializer()).createConsumer();
        testConsumer.subscribe(List.of(TOPIC, DEAD_LETTER_TOPIC));
    }

    @AfterEach
    void tearDown() {
        if (testConsumer != null) {
            testConsumer.close();
        }
        kafkaTemplates.forEach(template -> template.getProducerFactory().reset());
    }

    @Test
    void consumesAnUnderReviewEventFromKafkaWithoutPublishingAGrade() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(LEARNER_ID);
        String eventId = UUID.randomUUID().toString();
        String held = """
                {
                  "event_id": "%s", "event_type": "SCORE_UNDER_REVIEW", "event_version": 1,
                  "timestamp": "2026-09-27T15:00:04Z", "producer": "tema-07-llm-service",
                  "payload": {"attempt_id": "%s", "course_cohort_id": "%s", "learner_id": "%s",
                    "review_due_at": "2026-09-28T15:00:04Z"}
                }
                """.formatted(eventId, attempt.getId(), attempt.getCourseCohortId(), LEARNER_ID);

        sendScore(attempt.getId(), held);

        await().atMost(PATIENCE).untilAsserted(() -> {
            Optional<LlmCorrectionEntity> found = correctionRepository
                    .findFirstByAttemptIdOrderByResponseDatetimeDesc(attempt.getId());
            assertThat(found).isPresent();
            LlmCorrectionEntity saved = found.get();
            assertThat(saved.getLlmCallId()).isEqualTo(eventId);
            assertThat(saved.getStatus()).isEqualTo(LlmCorrectionStatus.UNDER_REVIEW);
            assertThat(saved.getScore()).isNull();
        });
    }

    @Test
    void publishesAttemptClosedFromOutboxAndConsumesScoreEventsFromTheSameTopic() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(LEARNER_ID);
        String cohortId = attempt.getCourseCohortId();

        transcriptService.appendExchange(attempt.getId(), "How do I start?",
                new TutorMessage("Identify the base case first.", TutorState.COMPLETED, CONVERSATION_ID));
        attemptFreezeService.freeze(attempt.getId(), "0123456789abcdef0123456789abcdef01234567");
        awaitProducerReady();
        outboxDispatcher.dispatch();

        ConsumerRecord<String, String> closedRecord = awaitAttemptClosedRecord(attempt.getId());
        assertThat(closedRecord.key()).isEqualTo(attempt.getId());
        assertThat(header(closedRecord, "eventType")).isEqualTo("ATTEMPT_CLOSED");
        assertThat(header(closedRecord, "eventId")).matches("[0-9a-f-]{36}");
        assertThat(header(closedRecord, "traceparent"))
                .matches("00-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-[0-9a-f]{2}");
        assertThat(header(closedRecord, "X-Request-Id")).isNotBlank();
        assertThat(closedRecord.headers().lastHeader("__TypeId__")).isNull();

        JsonNode body = objectMapper.readTree(closedRecord.value());
        assertThat(body.path("event_type").asText()).isEqualTo("ATTEMPT_CLOSED");
        assertThat(body.path("event_version").asInt()).isEqualTo(1);
        assertThat(body.path("producer").asText()).isEqualTo("tema-05-practice-service");
        assertThat(body.path("timestamp").asText()).endsWith("Z");
        assertThat(body.path("payload").path("attempt_id").asText()).isEqualTo(attempt.getId());
        assertThat(body.path("payload").path("course_cohort_id").asText()).isEqualTo(cohortId);
        assertThat(body.path("payload").path("learner_id").asText()).isEqualTo(LEARNER_ID);
        assertThat(body.path("payload").path("transcript")).hasSize(2);
        assertThat(outboxRepository.findById(UUID.fromString(body.path("event_id").asText())))
                .get()
                .extracting(row -> row.getStatus())
                .isEqualTo(LlmOutboxStatus.PUBLISHED);

        String scoreEventId = UUID.randomUUID().toString();
        String calculatedEvent = """
                {
                  "event_id": "%s",
                  "event_type": "SCORE_CALCULATED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T15:00:04.512Z",
                  "producer": "tema-07-llm-service",
                  "payload": {
                    "attempt_id": "%s",
                    "course_cohort_id": "%s",
                    "learner_id": "%s",
                    "rubric_version_id": "10000000-0000-0000-0000-000000000002",
                    "rubric_kind": "DEFAULT_INSTITUTIONAL",
                    "score": 84,
                    "dimensions": {
                      "autonomy": 80,
                      "clarity": 85,
                      "progression": 82,
                      "compliance": 90,
                      "efficiency": 83
                    },
                    "evaluator": {
                      "provider": "fake",
                      "model": "fake-evaluator-v1"
                    }
                  }
                }
                """.formatted(scoreEventId, attempt.getId(), cohortId, LEARNER_ID);

        sendScore(attempt.getId(), calculatedEvent);
        sendScore(attempt.getId(), calculatedEvent);

        await().atMost(PATIENCE).untilAsserted(() -> {
            Optional<LlmCorrectionEntity> found = correctionRepository
                    .findFirstByAttemptIdOrderByResponseDatetimeDesc(attempt.getId());
            assertThat(found).isPresent();
            LlmCorrectionEntity saved = found.get();
            assertThat(saved.getLlmCallId()).isEqualTo(scoreEventId);
            assertThat(saved.getScore()).isEqualTo(84.0);
            assertThat(saved.getStatus()).isEqualTo(LlmCorrectionStatus.DONE);
        });

        AttemptEntity deferredAttempt = fixture.createAttempt(LEARNER_ID);
        String deferredEventId = UUID.randomUUID().toString();
        String deferredEvent = """
                {
                  "event_id": "%s",
                  "event_type": "SCORE_DEFERRED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T15:01:00Z",
                  "producer": "tema-07-llm-service",
                  "payload": {
                    "attempt_id": "%s",
                    "course_cohort_id": "%s",
                    "learner_id": "%s",
                    "reason": "MODEL_UNAVAILABLE",
                    "retry_from": "2026-09-27T15:06:00Z"
                  }
                }
                """.formatted(deferredEventId, deferredAttempt.getId(), deferredAttempt.getCourseCohortId(), LEARNER_ID);

        sendScore(deferredAttempt.getId(), deferredEvent);

        await().atMost(PATIENCE).untilAsserted(() -> {
            Optional<LlmCorrectionEntity> found = correctionRepository
                    .findFirstByAttemptIdOrderByResponseDatetimeDesc(deferredAttempt.getId());
            assertThat(found).isPresent();
            LlmCorrectionEntity latest = found.get();
            assertThat(latest.getLlmCallId()).isEqualTo(deferredEventId);
            assertThat(latest.getStatus()).isEqualTo(LlmCorrectionStatus.PENDING);
            assertThat(latest.getScore()).isNull();
        });

        String finalScoreEventId = UUID.randomUUID().toString();
        String finalScoreEvent = """
                {
                  "event_id": "%s",
                  "event_type": "SCORE_CALCULATED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T15:06:01.000Z",
                  "producer": "tema-07-llm-service",
                  "payload": {
                    "attempt_id": "%s",
                    "course_cohort_id": "%s",
                    "learner_id": "%s",
                    "rubric_version_id": "10000000-0000-0000-0000-000000000002",
                    "rubric_kind": "DEFAULT_INSTITUTIONAL",
                    "score": 62,
                    "confidence": "LOW",
                    "dimensions": {
                      "autonomy": 60,
                      "clarity": 65,
                      "progression": 60,
                      "compliance": 65,
                      "efficiency": 60
                    },
                    "evaluator": {
                      "provider": "fake",
                      "model": "fake-evaluator-v1"
                    }
                  }
                }
                """.formatted(finalScoreEventId, deferredAttempt.getId(), deferredAttempt.getCourseCohortId(), LEARNER_ID);

        sendScore(deferredAttempt.getId(), finalScoreEvent);

        await().atMost(PATIENCE).untilAsserted(() -> {
            Optional<LlmCorrectionEntity> found = correctionRepository
                    .findFirstByAttemptIdOrderByResponseDatetimeDesc(deferredAttempt.getId());
            assertThat(found).isPresent();
            LlmCorrectionEntity completed = found.get();
            assertThat(completed.getLlmCallId()).isEqualTo(finalScoreEventId);
            assertThat(completed.getStatus()).isEqualTo(LlmCorrectionStatus.DONE);
            assertThat(completed.getScore()).isEqualTo(62.0);
            assertThat(completed.getMessage()).contains("\"confidence\":\"LOW\"");
            assertThat(completed.getAttempt().getId()).isEqualTo(deferredAttempt.getId());
        });

        ArgumentCaptor<LlmScoreUpdate> forwarded = ArgumentCaptor.forClass(LlmScoreUpdate.class);
        verify(scoreForwarder, times(3)).forward(forwarded.capture());
        List<LlmScoreUpdate> updates = forwarded.getAllValues();
        assertThat(updates.get(0).eventType()).isEqualTo("SCORE_CALCULATED");
        assertThat(updates.get(0).score()).isEqualTo(84);
        assertThat(updates.get(1).eventType()).isEqualTo("SCORE_DEFERRED");
        assertThat(updates.get(1).score()).isNull();
        assertThat(updates.get(2).eventType()).isEqualTo("SCORE_CALCULATED");
        assertThat(updates.get(2).score()).isEqualTo(62);
        assertThat(updates.get(2).detailJson()).contains("\"confidence\":\"LOW\"");
    }

    @Test
    void deadLettersUnexpectedProcessingFailuresAfterTheBoundedRetries() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(LEARNER_ID);
        String scoreEventId = UUID.randomUUID().toString();
        doThrow(new IllegalStateException("Tema 03 unavailable"))
                .when(scoreForwarder).forward(any(LlmScoreUpdate.class));
        String calculatedEvent = """
                {
                  "event_id": "%s",
                  "event_type": "SCORE_CALCULATED",
                  "event_version": 1,
                  "timestamp": "2026-09-27T15:00:04.512Z",
                  "producer": "tema-07-llm-service",
                  "payload": {
                    "attempt_id": "%s",
                    "course_cohort_id": "%s",
                    "learner_id": "%s",
                    "rubric_version_id": "10000000-0000-0000-0000-000000000002",
                    "rubric_kind": "DEFAULT_INSTITUTIONAL",
                    "score": 84,
                    "dimensions": {
                      "autonomy": 84,
                      "clarity": 84,
                      "progression": 84,
                      "compliance": 84,
                      "efficiency": 84
                    },
                    "evaluator": {"provider": "fake", "model": "fake-evaluator-v1"}
                  }
                }
                """.formatted(scoreEventId, attempt.getId(), attempt.getCourseCohortId(), LEARNER_ID);

        sendScore(attempt.getId(), calculatedEvent);

        ConsumerRecord<String, String> deadLetter = awaitRecord(DEAD_LETTER_TOPIC, attempt.getId());
        assertThat(deadLetter.value()).isEqualTo(calculatedEvent);
        verify(scoreForwarder, times(3)).forward(any(LlmScoreUpdate.class));
        assertThat(correctionRepository.findFirstByAttemptIdOrderByResponseDatetimeDesc(attempt.getId()))
                .isEmpty();
    }

    @Test
    void consumesTerminalEventsWithoutGradesThroughTheBroker() throws Exception {
        AttemptEntity noChat = fixture.createAttempt(LEARNER_ID);
        AttemptEntity exhausted = fixture.createAttempt(LEARNER_ID);
        String noChatEvent = resultEvent(noChat, "SCORE_NOT_EVALUATED", Map.of("reason", "NO_CHAT"));
        String exhaustedEvent = resultEvent(exhausted, "SCORE_DEFERRED_RETRY_EXHAUSTED",
                Map.of("attempt_count", 5, "occurred_at", "2026-10-09T12:00:00Z"));

        sendScore(noChat.getId(), noChatEvent);
        sendScore(exhausted.getId(), exhaustedEvent);
        sendScore(noChat.getId(), noChatEvent);

        await().atMost(PATIENCE).untilAsserted(() -> {
            assertThat(effectiveResults.find(noChat.getId())).get().satisfies(result -> {
                assertThat(result.getStatus()).isEqualTo(LlmCorrectionStatus.NOT_EVALUATED);
                assertThat(result.getScore()).isNull();
            });
            assertThat(effectiveResults.find(exhausted.getId())).get().satisfies(result -> {
                assertThat(result.getStatus()).isEqualTo(LlmCorrectionStatus.ERROR);
                assertThat(result.getScore()).isNull();
            });
            verify(scoreForwarder, times(2)).forward(any(LlmScoreUpdate.class));
        });
    }

    private String resultEvent(AttemptEntity attempt, String type, Map<String, Object> fields) throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>(fields);
        payload.put("attempt_id", attempt.getId());
        payload.put("course_cohort_id", attempt.getCourseCohortId());
        payload.put("learner_id", LEARNER_ID);
        return objectMapper.writeValueAsString(Map.of("event_id", UUID.randomUUID().toString(), "event_type", type,
                "event_version", 1, "timestamp", "2026-10-09T12:00:00Z", "producer", "tema-07-llm-service",
                "payload", payload));
    }

    private ConsumerRecord<String, String> awaitAttemptClosedRecord(String attemptId) {
        long deadline = System.currentTimeMillis() + ATTEMPT_CLOSED_PATIENCE.toMillis();
        while (System.currentTimeMillis() < deadline) {
            ConsumerRecords<String, String> records = KafkaTestUtils.getRecords(
                    testConsumer, Duration.ofMillis(250));
            for (ConsumerRecord<String, String> record : records) {
                if (attemptId.equals(record.key())
                        && "ATTEMPT_CLOSED".equals(header(record, "eventType"))) {
                    return record;
                }
            }
        }
        throw new AssertionError("Did not receive ATTEMPT_CLOSED for attempt " + attemptId
                + " after " + ATTEMPT_CLOSED_PATIENCE.toSeconds() + "s; producer state: " + producerState());
    }

    /**
     * Waits for the embedded broker metadata before the outbox sends, so the delivery does not
     * race the broker startup. The probe producer bounds every metadata attempt with
     * {@code max.block.ms}, and the shared template producer is warmed once the broker answers.
     */
    private void awaitProducerReady() {
        Map<String, Object> props = new HashMap<>(KafkaTestUtils.producerProps(embeddedKafka));
        props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 2_000);
        try (Producer<String, String> probe = new KafkaProducer<>(props,
                new StringSerializer(), new StringSerializer())) {
            await().atMost(PATIENCE).pollInterval(Duration.ofMillis(250))
                    .until(() -> metadataReady(probe));
        }
        llmKafkaTemplate.partitionsFor(TOPIC);
    }

    private boolean metadataReady(Producer<String, String> probe) {
        try {
            return !probe.partitionsFor(TOPIC).isEmpty();
        } catch (RuntimeException notReadyYet) {
            return false;
        }
    }

    private String producerState() {
        try {
            Map<String, Object> state = new LinkedHashMap<>();
            Map<MetricName, ? extends Metric> metrics = llmKafkaTemplate.metrics();
            for (Map.Entry<MetricName, ? extends Metric> metric : metrics.entrySet()) {
                if (PRODUCER_STATE_METRICS.contains(metric.getKey().name())) {
                    state.put(metric.getKey().name(), metric.getValue().metricValue());
                }
            }
            return state.isEmpty() ? "no metrics yet" : state.toString();
        } catch (RuntimeException unavailable) {
            return "unavailable (" + unavailable.getClass().getSimpleName() + ")";
        }
    }

    private void sendScore(String attemptId, String body) throws Exception {
        JsonNode envelope = objectMapper.readTree(body);
        ProducerRecord<String, String> record = new ProducerRecord<>(TOPIC, attemptId, body);
        record.headers().add(new RecordHeader("eventId",
                envelope.path("event_id").asText().getBytes(StandardCharsets.UTF_8)));
        record.headers().add(new RecordHeader("eventType",
                envelope.path("event_type").asText().getBytes(StandardCharsets.UTF_8)));
        record.headers().add(new RecordHeader("traceparent",
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
                        .getBytes(StandardCharsets.UTF_8)));
        record.headers().add(new RecordHeader("X-Request-Id",
                "llm-integration-test".getBytes(StandardCharsets.UTF_8)));
        llmKafkaTemplate.send(record).get();
    }

    private ConsumerRecord<String, String> awaitRecord(String topic, String key) {
        long deadline = System.currentTimeMillis() + PATIENCE.toMillis();
        while (System.currentTimeMillis() < deadline) {
            ConsumerRecords<String, String> records = KafkaTestUtils.getRecords(
                    testConsumer, Duration.ofMillis(250));
            for (ConsumerRecord<String, String> record : records) {
                if (topic.equals(record.topic()) && key.equals(record.key())) {
                    return record;
                }
            }
        }
        throw new AssertionError("Did not receive record " + key + " from " + topic);
    }

    private String header(ConsumerRecord<String, String> record, String name) {
        var found = record.headers().lastHeader(name);
        return found == null ? null : new String(found.value(), StandardCharsets.UTF_8);
    }
}
