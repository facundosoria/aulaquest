package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchOutcome;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SandboxDispatcher;
import ar.edu.utn.frc.tup.p4.engine.sweeper.PartialCorrectionSweeper;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventBusKafkaConfiguration;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.services.EngineProfileSeeder;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.SandboxFixtures;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Captures exactly what leaves for Motor on the asynchronous path: the evaluation is
 * stored as partial, the {@code EXECUTION_COMPLETED} notice arrives through the bus, the
 * result is read through the claim check (mocked) and the correction is finalized and
 * announced. A test consumer reads the real record from the {@code challenges.events}
 * topic, so the assertions and the logged JSON are the wire format and not a model of it.
 * Nothing here is transactional, because the consumer thread has to see what the request
 * committed.
 */
@SpringBootTest(properties = {
        "app.engine.sandbox.mode=kafka",
        "app.events.kafka.enabled=true",
        "spring.kafka.bootstrap-servers=${app.test.motor.kafka.bootstrap-servers}",
        "app.engine.kafka.retry-interval-ms=50",
        "app.engine.kafka.retries=1",
        "app.engine.sandbox-client.result-schema=v1"
})
@AutoConfigureMockMvc
@EmbeddedKafka(bootstrapServersProperty = "app.test.motor.kafka.bootstrap-servers", partitions = 1,
        topics = {"sandbox.events", "sandbox.events.DLT", "challenges.events"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MotorEventAsyncTest {

    @AfterAll
    static void clearsEmbeddedKafkaProperties() {
        System.clearProperty("spring.embedded.kafka.brokers");
        System.clearProperty("app.test.motor.kafka.bootstrap-servers");
    }

    @Autowired
    @Qualifier(PlatformEventBusKafkaConfiguration.PLATFORM_EVENT_OUTBOX_SCHEDULER)
    private ThreadPoolTaskScheduler platformEventOutboxScheduler;

    @AfterAll
    void stopsTheOutboxSchedulerAfterTheKafkaScenarios() {
        platformEventOutboxScheduler.shutdown();
    }

    private static final String EVALUATE_PATH = "/api/practical-challenge/engine/evaluate";

    private static final String SANDBOX_TOPIC = "sandbox.events";

    private static final String MOTOR_TOPIC = "challenges.events";

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private static final Duration PATIENCE = Duration.ofSeconds(60);

    private static final Set<String> ENVELOPE_FIELDS = Set.of(
            "event_id", "event_type", "event_version", "timestamp", "producer", "payload", "organization_id");

    private static final Set<String> PAYLOAD_FIELDS = Set.of("attempt_id", "quality", "status", "correction_id",
            "criteria", "course_id", "course_cohort_id", "student_id", "challenge_id", "feedback_language");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmbeddedKafkaBroker broker;

    @Autowired
    private List<KafkaTemplate<?, ?>> kafkaTemplates;

    @Autowired
    private EngineProfileSeeder seeder;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private EngineCorrectionJpaRepository correctionRepository;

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
    private PartialCorrectionSweeper sweeper;

    @MockitoBean
    private WorkspaceService workspaceService;

    @MockitoBean
    private SandboxResultClient resultClient;

    @MockitoBean
    private SandboxDispatcher dispatcher;

    private KafkaTemplate<String, Object> producer;

    private Consumer<String, String> motorEvents;

    @BeforeEach
    void seedsTheProfilesAndConnectsToTheBus() {
        seeder.seed();
        when(workspaceService.getFrozenSubmissionFiles(any()))
                .thenReturn(List.of(new WorkspaceFile("Main.java", "public class Main { }")));
        when(dispatcher.isAsynchronous()).thenReturn(true);
        when(dispatcher.dispatch(any(), any(), any(), any())).thenReturn(DispatchOutcome.pending());
        producer = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(
                Map.<String, Object>of("bootstrap.servers", broker.getBrokersAsString()),
                new StringSerializer(), new JacksonJsonSerializer<>()));
        motorEvents = new DefaultKafkaConsumerFactory<>(Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-motor-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer()).createConsumer();
        motorEvents.subscribe(List.of(MOTOR_TOPIC));
    }

    @AfterEach
    void disconnects() {
        producer.destroy();
        motorEvents.close();
        kafkaTemplates.forEach(template -> template.getProducerFactory().reset());
    }

    @Test
    void aCompletedCorrectionLeavesForMotorWithANumericQuality() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt);
        String executionId = recordRunId(attempt);
        when(resultClient.fetchResult(executionId)).thenReturn(SandboxFixtures.suiteRan(3, 0));

        publishCompletionNotice(executionId, attempt.getOrganizationId());

        ConsumerRecord<String, String> record = awaitMotorRecord(attempt.getId(), "COMPLETED");
        JsonNode event = captured("COMPLETED", record);
        assertEnvelope(record, event, attempt);
        JsonNode payload = event.get("payload");
        assertEquals(PAYLOAD_FIELDS, fieldNames(payload));
        assertTrue(java.util.UUID.fromString(payload.get("correction_id").asString()) != null);
        assertTrue(payload.get("quality").isNumber(), "quality should be numeric: " + payload);
        assertTrue(payload.get("quality").decimalValue().signum() > 0);
    }

    @Test
    void aSolutionThatDidNotCompileLeavesForMotorWithANullQuality() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt);
        String executionId = recordRunId(attempt);
        when(resultClient.fetchResult(executionId)).thenReturn(SandboxFixtures.finished(40, "Main.java:3: error"));

        publishCompletionNotice(executionId, attempt.getOrganizationId());

        ConsumerRecord<String, String> record = awaitMotorRecord(attempt.getId(), "NO_COMPILE");
        JsonNode event = captured("NO_COMPILE", record);
        assertEnvelope(record, event, attempt);
        JsonNode payload = event.get("payload");
        assertEquals(PAYLOAD_FIELDS, fieldNames(payload));
        assertTrue(java.util.UUID.fromString(payload.get("correction_id").asString()) != null);
        assertTrue(payload.has("quality"), "the quality key must be present even when it is null");
        assertTrue(payload.get("quality").isNull());
    }

    @Test
    void aCorrectionTheSweeperGaveUpLeavesForMotorAsErrorWithANullQuality() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt);

        sweeper.sweep(Instant.now().plus(Duration.ofHours(4)));

        ConsumerRecord<String, String> record = awaitMotorRecord(attempt.getId(), "ERROR");
        JsonNode event = captured("ERROR", record);
        assertEnvelope(record, event, attempt);
        JsonNode payload = event.get("payload");
        assertEquals(PAYLOAD_FIELDS, fieldNames(payload));
        assertTrue(java.util.UUID.fromString(payload.get("correction_id").asString()) != null);
        assertTrue(payload.get("quality").isNull());
    }

    /**
     * Asserts the envelope of the event: the type, the version, the producer, an ISO-8601
     * timestamp, the attempt as the record key and the payload that names the same attempt.
     */
    private void assertEnvelope(ConsumerRecord<String, String> record, JsonNode event, AttemptEntity attempt) {
        assertEquals(ENVELOPE_FIELDS, fieldNames(event));
        assertEquals("CHALLENGE_CORRECTED", event.get("event_type").asString());
        assertEquals(1, event.get("event_version").asInt());
        assertEquals("tema-05-practical-challenge-service", event.get("producer").asString());
        Instant.parse(event.get("timestamp").asString());
        assertEquals(attempt.getId(), record.key());
        assertEquals(attempt.getId(), event.get("payload").get("attempt_id").asString());
        JsonNode payload = event.get("payload");
        assertEquals(JSON.valueToTree(attempt.getPracticalChallenge().getCourseId()), payload.get("course_id"));
        assertEquals(JSON.valueToTree(attempt.getCourseCohortId() == null
                ? attempt.getPracticalChallenge().getCourseCohortId() : attempt.getCourseCohortId()),
                payload.get("course_cohort_id"));
        assertEquals(JSON.valueToTree(attempt.getStudentId()), payload.get("student_id"));
        assertEquals(JSON.valueToTree(attempt.getPracticalChallenge().getChallengeId()), payload.get("challenge_id"));
        assertEquals(attempt.getOrganizationId().toString(), event.get("organization_id").asString());
        assertEquals(attempt.getOrganizationId().toString(), new String(
                record.headers().lastHeader("organization_id").value(), java.nio.charset.StandardCharsets.UTF_8));
        UUID.fromString(event.get("event_id").asString());
    }

    /**
     * Logs the full record as it travelled, so it can be read in the test output.
     */
    private JsonNode captured(String label, ConsumerRecord<String, String> record) {
        JsonNode event = JSON.readTree(record.value());
        System.out.println("[MOTOR-EVENT " + label + "] topic=" + record.topic() + " key=" + record.key()
                + "\n" + JSON.writerWithDefaultPrettyPrinter().writeValueAsString(event));
        return event;
    }

    private Set<String> fieldNames(JsonNode node) {
        return Set.copyOf(node.propertyNames());
    }

    private AttemptEntity newAttempt() {
        return new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt("10000000-0000-4000-8000-000000000001");
    }

    /**
     * What the component that sends the code to the sandbox does: it writes the id of the run
     * in the pending execution of the attempt.
     */
    private String recordRunId(AttemptEntity attempt) {
        String executionId = UUID.randomUUID().toString();
        new TransactionTemplate(transactionManager).executeWithoutResult(unused ->
                partial(attempt).orElseThrow().getExecution().recordSandboxExecutionId(executionId));
        return executionId;
    }

    private Optional<EngineCorrectionEntity> partial(AttemptEntity attempt) {
        return correctionRepository.findFirstByAttemptIdAndStatusOrderByCreationDatetimeDesc(
                attempt.getId(), EngineCorrectionStatus.PARTIAL);
    }

    private void evaluate(AttemptEntity attempt) throws Exception {
        mockMvc.perform(post(EVALUATE_PATH)
                        .headers(student())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"submission_id\":\"" + attempt.getId() + "\",\"challenge_id\":\"" + attempt.getPracticalChallenge().getId() + "\","
                                + "\"language\":\"JAVA\",\"code\":\"public class Main { }\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL_PENDING"));
        assertTrue(partial(attempt).isPresent());
    }

    private void publishCompletionNotice(String executionId, UUID organizationId) throws Exception {
        var event = new EventEnvelope<>(UUID.randomUUID(), "EXECUTION_COMPLETED", 1, Instant.now(), "tema-06-sandbox",
                SandboxExecutionCompletedPayload.builder().executionId(executionId).status("COMPLETED").build(),
                organizationId);
        var record = new org.apache.kafka.clients.producer.ProducerRecord<String, Object>(SANDBOX_TOPIC, executionId, event);
        record.headers().add("organization_id",
                organizationId.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        producer.send(record).get();
    }

    /**
     * Waits for the record of an attempt with a given status to reach the topic of Motor.
     */
    private ConsumerRecord<String, String> awaitMotorRecord(String attemptId, String status) {
        ConsumerRecord<String, String>[] found = new ConsumerRecord[1];
        await().atMost(PATIENCE).until(() -> {
            for (ConsumerRecord<String, String> record : KafkaTestUtils.getRecords(motorEvents, Duration.ofSeconds(1))) {
                JsonNode event = JSON.readTree(record.value());
                if (attemptId.equals(record.key()) && status.equals(event.get("payload").get("status").asString())) {
                    found[0] = record;
                }
            }
            return found[0] != null;
        });
        return found[0];
    }

    private HttpHeaders student() {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, "10000000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        headers.add(IdentityHeaders.USER_ROLES, "STUDENT");
        return headers;
    }
}
