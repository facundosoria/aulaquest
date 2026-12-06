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
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventOutboxRepository;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The asynchronous flow end to end, against an embedded broker: the evaluation
 * is stored as partial and answered as pending, then the {@code EXECUTION_COMPLETED}
 * notice arrives through the bus, the result is read through the claim check
 * (mocked here) and the correction is completed. It runs with the sandbox mode
 * set to {@code kafka}. Nothing here is transactional, because the consumer
 * thread has to see what the request committed. The component that sends the
 * code is simulated by writing the id of the run in the pending execution.
 */
@SpringBootTest(properties = {
        "app.engine.sandbox.mode=kafka",
        "app.events.kafka.enabled=true",
        "spring.kafka.bootstrap-servers=${app.test.sandbox.kafka.bootstrap-servers}",
        "app.engine.kafka.retry-interval-ms=50",
        "app.engine.kafka.retries=1",
        "app.engine.sandbox-client.result-schema=v1"
})
@AutoConfigureMockMvc
@EmbeddedKafka(bootstrapServersProperty = "app.test.sandbox.kafka.bootstrap-servers", partitions = 1,
        topics = {"sandbox.events", "sandbox.events.DLT", "challenges.events"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SandboxAsyncFlowIntegrationTest {

    @AfterAll
    static void clearsEmbeddedKafkaProperties() {
        System.clearProperty("spring.embedded.kafka.brokers");
        System.clearProperty("app.test.sandbox.kafka.bootstrap-servers");
    }

    @Autowired
    @Qualifier(PlatformEventBusKafkaConfiguration.PLATFORM_EVENT_OUTBOX_SCHEDULER)
    private ThreadPoolTaskScheduler platformEventOutboxScheduler;

    @AfterAll
    void stopsTheOutboxSchedulerAfterTheKafkaScenarios() {
        platformEventOutboxScheduler.shutdown();
    }

    @Autowired
    private PlatformEventOutboxRepository platformEventOutbox;

    private static final String EVALUATE_PATH = "/api/practical-challenge/engine/evaluate";

    private static final String TOPIC = "sandbox.events";

    private static final String DEAD_LETTER_TOPIC = "sandbox.events.DLT";

    private static final String MOTOR_TOPIC = "challenges.events";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String NOTICE_TYPE = "EXECUTION_COMPLETED";

    private static final Duration PATIENCE = Duration.ofSeconds(60);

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

    @Autowired
    private SandboxClientProperties clientProperties;

    @MockitoBean
    private WorkspaceService workspaceService;

    @MockitoBean
    private SandboxResultClient resultClient;

    @MockitoBean
    private SandboxDispatcher dispatcher;

    private KafkaTemplate<String, Object> producer;

    private Consumer<String, String> deadLetters;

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
        deadLetters = new DefaultKafkaConsumerFactory<>(Map.<String, Object>of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-dlt-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer()).createConsumer();
        deadLetters.subscribe(List.of(DEAD_LETTER_TOPIC));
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
        deadLetters.close();
        motorEvents.close();
        kafkaTemplates.forEach(template -> template.getProducerFactory().reset());
    }

    @Test
    void evaluatingStoresAPartialCorrectionAndTheCompletionNoticeCompletesIt() throws Exception {
        AttemptEntity attempt = newAttempt();

        evaluate(attempt).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PARTIAL_PENDING"))
                .andExpect(jsonPath("$.quality").value(nullValue()))
                .andExpect(jsonPath("$.tests_total").value(0));
        assertTrue(correction(attempt, EngineCorrectionStatus.PARTIAL).isPresent());
        assertTrue(correction(attempt, EngineCorrectionStatus.COMPLETED).isEmpty());
        String executionId = recordRunId(attempt);
        when(resultClient.fetchResult(executionId)).thenReturn(passing(3, 3));

        publish(NOTICE_TYPE, executionId, "COMPLETED");

        awaitStatus(attempt, EngineCorrectionStatus.COMPLETED);
        EngineCorrectionEntity completed = correction(attempt, EngineCorrectionStatus.COMPLETED).orElseThrow();
        assertEquals("PASSED", completed.getSuggestedVerdict());
        assertTrue(completed.getQuality().signum() > 0);
        assertTrue(correction(attempt, EngineCorrectionStatus.PARTIAL).isEmpty());
    }

    @Test
    void theEventAndTheGradingJobAnswerOfSandboxCompleteTheCorrectionThroughTheRealConsumer() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        String executionId = recordRunId(attempt);
        String previousSchema = clientProperties.getResultSchema();
        clientProperties.setResultSchema("grading-job");
        try {
            SandboxGradingJobPayload answer = SandboxContractFixtures.gradingJob("get-execution-completed.json");
            answer.setExecutionId(executionId);
            when(resultClient.fetchGradingJobResult(executionId)).thenReturn(answer);
            String event = SandboxContractFixtures.raw("execution-completed-event.json")
                    .replace("550e8400-e29b-41d4-a716-446655440000", executionId);

            var envelope = (tools.jackson.databind.node.ObjectNode) JSON.readTree(event);
            envelope.put("organization_id", attempt.getOrganizationId().toString());
            publishRaw(executionId, JSON.writeValueAsString(envelope), attempt.getOrganizationId());

            awaitStatus(attempt, EngineCorrectionStatus.COMPLETED);
            verify(resultClient, never()).fetchResult(executionId);
            assertTrue(correction(attempt, EngineCorrectionStatus.PARTIAL).isEmpty());
        } finally {
            clientProperties.setResultSchema(previousSchema);
        }
    }

    @Test
    void theIdTheWayThereBringsBackIsWrittenInThePendingExecutionAndTheNoticeMatchesIt() throws Exception {
        AttemptEntity attempt = newAttempt();
        String executionId = UUID.randomUUID().toString();
        when(dispatcher.dispatch(any(), any(), any(), any())).thenReturn(DispatchOutcome.pending(executionId));
        when(resultClient.fetchResult(executionId)).thenReturn(passing(2, 2));

        evaluate(attempt).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PARTIAL_PENDING"));

        assertEquals(executionId, new TransactionTemplate(transactionManager).execute(unused ->
                correction(attempt, EngineCorrectionStatus.PARTIAL).orElseThrow().getExecution().getSandboxExecutionId()));
        publish(NOTICE_TYPE, executionId, "COMPLETED");
        awaitStatus(attempt, EngineCorrectionStatus.COMPLETED);
    }

    @Test
    void anOutcomeWithoutAnIdLeavesThePendingExecutionWithoutOne() throws Exception {
        AttemptEntity attempt = newAttempt();

        evaluate(attempt).andExpect(status().isOk());

        assertNull(new TransactionTemplate(transactionManager).execute(unused ->
                correction(attempt, EngineCorrectionStatus.PARTIAL).orElseThrow().getExecution().getSandboxExecutionId()));
    }

    @Test
    void theFinalCorrectionIsPublishedToMotorWithTheLeanPayload() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        String executionId = recordRunId(attempt);
        when(resultClient.fetchResult(executionId)).thenReturn(passing(3, 3));

        publish(NOTICE_TYPE, executionId, "COMPLETED");

        awaitStatus(attempt, EngineCorrectionStatus.COMPLETED);
        JsonNode event = awaitMotorEvent(attempt.getId(), "COMPLETED");
        assertEquals("CHALLENGE_CORRECTED", event.get("event_type").asString());
        assertEquals("tema-05-practical-challenge-service", event.get("producer").asString());
        assertEquals(1, event.get("event_version").asInt());
        assertEquals(attempt.getId(), event.get("payload").get("attempt_id").asString());
        assertTrue(event.get("payload").get("quality").decimalValue().signum() > 0);
    }

    @Test
    void aSolutionThatDidNotCompileIsPublishedToMotorWithoutQuality() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        String executionId = recordRunId(attempt);
        when(resultClient.fetchResult(executionId)).thenReturn(
                SandboxFixtures.finished(40, "Main.java:3: error"));

        publish(NOTICE_TYPE, executionId, "COMPLETED");

        JsonNode event = awaitMotorEvent(attempt.getId(), "NO_COMPILE");
        assertTrue(event.get("payload").get("quality").isNull());
    }

    @Test
    void aPartialCorrectionPublishesNothingToMotor() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        recordRunId(attempt);

        awaitAMarkerRun();

        assertTrue(motorRecordsOf(attempt.getId()).isEmpty());
    }

    @Test
    void theSweeperGivesUpAStuckCorrectionAndTellsMotorSoItStopsWaiting() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());

        sweeper.sweep(Instant.now().plus(Duration.ofHours(4)));

        awaitStatus(attempt, EngineCorrectionStatus.ERROR);
        JsonNode event = awaitMotorEvent(attempt.getId(), "ERROR");
        assertTrue(event.get("payload").get("quality").isNull());
        assertNull(correction(attempt, EngineCorrectionStatus.ERROR).orElseThrow().getQuality());
    }

    @Test
    void aLateResultOfARunWithAnIdIsFinalizedBySweeperInsteadOfBeingReportedAsError() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        String executionId = recordRunId(attempt);
        when(resultClient.fetchResult(executionId)).thenReturn(passing(2, 2));

        sweeper.sweep(Instant.now().plus(Duration.ofHours(4)));

        awaitStatus(attempt, EngineCorrectionStatus.COMPLETED);
        assertTrue(correction(attempt, EngineCorrectionStatus.ERROR).isEmpty());
        awaitMotorEvent(attempt.getId(), "COMPLETED");
    }

    @Test
    void aNoticeThatArrivesAfterTheSweeperGaveUpDoesNotReviveTheCorrection() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        String executionId = recordRunId(attempt);
        when(resultClient.fetchResult(executionId)).thenReturn(
                SandboxExecutionResultPayload.builder().status("RUNNING").build());
        sweeper.sweep(Instant.now().plus(Duration.ofHours(4)));
        awaitStatus(attempt, EngineCorrectionStatus.ERROR);
        when(resultClient.fetchResult(executionId)).thenReturn(passing(2, 2));

        publish(NOTICE_TYPE, executionId, "COMPLETED");
        awaitAMarkerRun();

        assertTrue(correction(attempt, EngineCorrectionStatus.COMPLETED).isEmpty());
        assertTrue(correction(attempt, EngineCorrectionStatus.ERROR).isPresent());
        awaitMotorEvent(attempt.getId(), "ERROR");
        assertEquals(1, platformEventOutbox.findAll().stream()
                .filter(row -> attempt.getId().equals(row.getMessageKey())).count());
    }

    @Test
    void aNoticeOfARunNobodyRecordedIsIgnoredWithoutFetchingIt() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        recordRunId(attempt);
        String unknown = UUID.randomUUID().toString();

        publish(NOTICE_TYPE, unknown, "COMPLETED");
        awaitAMarkerRun();

        verify(resultClient, never()).fetchResult(unknown);
        assertTrue(correction(attempt, EngineCorrectionStatus.PARTIAL).isPresent());
    }

    @Test
    void aDuplicatedNoticeDoesNotReprocessTheCorrection() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        String executionId = recordRunId(attempt);
        when(resultClient.fetchResult(executionId)).thenReturn(passing(2, 2));
        publish(NOTICE_TYPE, executionId, "COMPLETED");
        awaitStatus(attempt, EngineCorrectionStatus.COMPLETED);
        EngineCorrectionEntity first = correction(attempt, EngineCorrectionStatus.COMPLETED).orElseThrow();

        publish(NOTICE_TYPE, executionId, "COMPLETED");
        awaitAMarkerRun();

        EngineCorrectionEntity after = correction(attempt, EngineCorrectionStatus.COMPLETED).orElseThrow();
        assertEquals(first.getVersion(), after.getVersion());
        assertEquals(0, first.getQuality().compareTo(after.getQuality()));
        verify(resultClient, times(1)).fetchResult(executionId);
    }

    @Test
    void anEventOfAnotherTypeInTheSameTopicIsIgnored() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        String executionId = recordRunId(attempt);

        publish("EXECUTION_STARTED", executionId, "COMPLETED");
        awaitAMarkerRun();

        verify(resultClient, never()).fetchResult(executionId);
        assertTrue(correction(attempt, EngineCorrectionStatus.PARTIAL).isPresent());
    }

    @Test
    void aCompilationErrorInTheResultEndsTheCorrectionAsNoCompile() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        String executionId = recordRunId(attempt);
        when(resultClient.fetchResult(executionId)).thenReturn(SandboxFixtures.finished(40, "Main.java:3: error"));

        publish(NOTICE_TYPE, executionId, "COMPLETED");

        awaitStatus(attempt, EngineCorrectionStatus.NO_COMPILE);
        assertNull(correction(attempt, EngineCorrectionStatus.NO_COMPILE).orElseThrow().getQuality());
    }

    @Test
    void aTimedOutRunIsGradedWithoutFetchingTheResult() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        String executionId = recordRunId(attempt);

        publish(NOTICE_TYPE, executionId, "TIMEOUT");

        awaitStatus(attempt, EngineCorrectionStatus.COMPLETED);
        assertEquals("NOT_PASSED", correction(attempt, EngineCorrectionStatus.COMPLETED).orElseThrow().getSuggestedVerdict());
        verify(resultClient, never()).fetchResult(executionId);
    }

    @Test
    void aMemoryLimitedRunIsGradedWithoutFetchingTheResult() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        String executionId = recordRunId(attempt);

        publish(NOTICE_TYPE, executionId, "MEMORY_LIMIT");

        awaitStatus(attempt, EngineCorrectionStatus.COMPLETED);
        verify(resultClient, never()).fetchResult(executionId);
    }

    @Test
    void aFailureOfTheSandboxIsNotGradedAndClosesTheCorrectionAsAnEnvironmentFailure() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        String executionId = recordRunId(attempt);

        publish(NOTICE_TYPE, executionId, "INTERNAL_ERROR");
        awaitStatus(attempt, EngineCorrectionStatus.ERROR);

        verify(resultClient, never()).fetchResult(executionId);
        EngineCorrectionEntity closed = correction(attempt, EngineCorrectionStatus.ERROR).orElseThrow();
        assertNull(closed.getQuality());
        assertTrue(correction(attempt, EngineCorrectionStatus.PARTIAL).isEmpty());
        assertTrue(correction(attempt, EngineCorrectionStatus.NO_COMPILE).isEmpty());
    }

    @Test
    void aResultThatCannotBeReadIsRetriedThenParkedAndTheNextOneIsStillProcessed() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        String executionId = recordRunId(attempt);
        when(resultClient.fetchResult(executionId)).thenThrow(new SandboxResultUnavailableException("gateway down"));

        publish(NOTICE_TYPE, executionId, "COMPLETED");
        awaitAMarkerRun();

        assertTrue(awaitDeadLetterContaining(executionId));
        verify(resultClient, times(2)).fetchResult(executionId);
        assertTrue(correction(attempt, EngineCorrectionStatus.PARTIAL).isPresent());
    }

    @Test
    void aNoticeThatCannotBeUnderstoodIsParkedAndTheNextOneIsStillProcessed() throws Exception {
        String marker = UUID.randomUUID().toString();
        publish(NOTICE_TYPE, marker, "NOT_A_STATUS");

        awaitAMarkerRun();

        assertTrue(awaitDeadLetterContaining(marker));
    }

    @Test
    void aRecordThatIsNotJsonIsParkedAndTheNextOneIsStillProcessed() throws Exception {
        String marker = "garbage-" + UUID.randomUUID();
        publishRaw(null, marker + " this is not json");

        awaitAMarkerRun();

        assertTrue(awaitDeadLetterContaining(marker));
    }

    private AttemptEntity newAttempt() {
        return new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt("10000000-0000-4000-8000-000000000001");
    }

    private void publishRaw(String key, String value) throws Exception {
        publishRaw(key, value, null);
    }

    private void publishRaw(String key, String value, UUID organizationId) throws Exception {
        KafkaTemplate<String, String> template = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(
                Map.<String, Object>of("bootstrap.servers", broker.getBrokersAsString()),
                new StringSerializer(), new StringSerializer()));
        try {
            var record = new org.apache.kafka.clients.producer.ProducerRecord<String, String>(TOPIC, key, value);
            if (organizationId != null) {
                record.headers().add("organization_id",
                        organizationId.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            template.send(record).get();
        } finally {
            template.destroy();
        }
    }

    /**
     * Completes the run of another attempt: once it is completed, every record published
     * before it has been consumed.
     */
    private void awaitAMarkerRun() throws Exception {
        AttemptEntity marker = newAttempt();
        evaluate(marker).andExpect(status().isOk());
        String executionId = recordRunId(marker);
        when(resultClient.fetchResult(executionId)).thenReturn(passing(1, 1));
        publish(NOTICE_TYPE, executionId, "COMPLETED");
        awaitStatus(marker, EngineCorrectionStatus.COMPLETED);
    }

    /**
     * What the component that sends the code to the sandbox does: it writes the id of the run,
     * which the 202 answered, in the pending execution of the attempt.
     */
    private String recordRunId(AttemptEntity attempt) {
        String executionId = UUID.randomUUID().toString();
        new TransactionTemplate(transactionManager).executeWithoutResult(unused ->
                correction(attempt, EngineCorrectionStatus.PARTIAL).orElseThrow().getExecution()
                        .recordSandboxExecutionId(executionId));
        return executionId;
    }

    private ResultActions evaluate(AttemptEntity attempt) throws Exception {
        return mockMvc.perform(post(EVALUATE_PATH)
                .headers(student())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"submission_id\":\"" + attempt.getId() + "\",\"challenge_id\":\"" + attempt.getPracticalChallenge().getId() + "\","
                        + "\"language\":\"JAVA\",\"code\":\"public class Main { }\"}"));
    }

    private SandboxExecutionResultPayload passing(int passed, int total) {
        return SandboxFixtures.suiteRan(passed, total - passed);
    }

    @Autowired
    private SandboxOrganizationResolver sandboxOwners;

    @Test
    void anEventWithoutTenantHeadersIsParkedWithoutMutatingTheCorrection() throws Exception {
        AttemptEntity attempt = newAttempt();
        evaluate(attempt).andExpect(status().isOk());
        String executionId = recordRunId(attempt);
        producer.send(TOPIC, executionId, new EventEnvelope<>(UUID.randomUUID(), NOTICE_TYPE, 1, Instant.now(),
                "sandbox-service", SandboxExecutionCompletedPayload.builder().executionId(executionId)
                        .status("TIMEOUT").build(), attempt.getOrganizationId())).get();
        assertTrue(awaitDeadLetterContaining(executionId));
        assertTrue(correction(attempt, EngineCorrectionStatus.PARTIAL).isPresent());
        verify(resultClient, never()).fetchResult(executionId);
        awaitAMarkerRun();
    }

    private void publish(String eventType, String executionId, String status) throws Exception {
        UUID tenant = sandboxOwners.findExecutionOrganization(executionId)
                .orElse(UUID.fromString("7e570000-0000-4000-8000-000000000001"));
        var event = new EventEnvelope<>(UUID.randomUUID(), eventType, 1, Instant.now(),
                "tema-06-sandbox", SandboxExecutionCompletedPayload.builder().executionId(executionId).status(status).build(),
                tenant);
        var record = new org.apache.kafka.clients.producer.ProducerRecord<String, Object>(TOPIC, executionId, event);
        record.headers().add("organization_id", tenant.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        producer.send(record).get();
    }

    private Optional<EngineCorrectionEntity> correction(AttemptEntity attempt, EngineCorrectionStatus status) {
        return correctionRepository.findFirstByAttemptIdAndStatusOrderByCreationDatetimeDesc(attempt.getId(), status);
    }

    private void awaitStatus(AttemptEntity attempt, EngineCorrectionStatus status) {
        await().atMost(PATIENCE).untilAsserted(() -> assertTrue(correction(attempt, status).isPresent()));
    }

    /**
     * Waits for the event of an attempt with a given status to reach the topic of Motor.
     */
    private JsonNode awaitMotorEvent(String attemptId, String status) {
        long deadline = System.currentTimeMillis() + PATIENCE.toMillis();
        while (System.currentTimeMillis() < deadline) {
            for (ConsumerRecord<String, String> record : KafkaTestUtils.getRecords(motorEvents, Duration.ofSeconds(1))) {
                JsonNode event = JSON.readTree(record.value());
                if (attemptId.equals(record.key()) && status.equals(event.get("payload").get("status").asString())) {
                    return event;
                }
            }
        }
        throw new AssertionError("No " + status + " event of " + attemptId + " reached Motor");
    }

    /**
     * The records of an attempt that reached Motor by now.
     */
    private List<ConsumerRecord<String, String>> motorRecordsOf(String attemptId) {
        List<ConsumerRecord<String, String>> found = new java.util.ArrayList<>();
        for (int poll = 0; poll < 3; poll++) {
            for (ConsumerRecord<String, String> record : KafkaTestUtils.getRecords(motorEvents, Duration.ofSeconds(1))) {
                if (attemptId.equals(record.key())) {
                    found.add(record);
                }
            }
        }
        return found;
    }

    private boolean awaitDeadLetterContaining(String marker) {
        long deadline = System.currentTimeMillis() + PATIENCE.toMillis();
        while (System.currentTimeMillis() < deadline) {
            for (ConsumerRecord<String, String> record : KafkaTestUtils.getRecords(deadLetters, Duration.ofSeconds(1))) {
                if (record.value() != null && record.value().contains(marker)) {
                    return true;
                }
            }
        }
        return false;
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
