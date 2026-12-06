package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.administration.services.audit.CourseAuditNameResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.CourseAuditNames;
import ar.edu.utn.frc.tup.p4.reporting.configs.CourseAuditProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.SurveyIngestionProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEvent;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.CourseAuditProjector;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Exercises the real Kafka listener, audit transaction and retry recovery. */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@RequiredArgsConstructor
@DisplayName("Course audit ingestion through Kafka and PostgreSQL")
class CourseEventConsumerAuditIntegrationTest {

    /** Production-compatible database with all migrations. */
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    /** Real broker, including the source and dead-letter topics. */
    @Container
    private static final ConfluentKafkaContainer KAFKA =
            new ConfluentKafkaContainer("confluentinc/cp-kafka:7.6.0");

    /** Source topic under test. */
    private static final String TOPIC = "courses.events";

    /** Independent audit processing identity. */
    private static final String AUDIT_CONSUMER = "courses-audit-consumer";

    /** Maximum allowance for listener assignment, retries and commit. */
    private static final Duration TIMEOUT = Duration.ofSeconds(45);

    /** Short broker polling interval. */
    private static final Duration POLL = Duration.ofMillis(200);

    /** Initial delivery plus the production retry budget. */
    private static final int DELIVERIES = 4;

    /** Organization reported by the committed course fixtures. */
    private static final UUID ORGANIZATION = UUID.fromString("22222222-2222-4222-8222-222222222222");

    /** Cohort reported by the committed course fixtures. */
    private static final String COHORT = "abcdef12-3456-4789-abcd-0123456789ab";

    /** Sends records through the real listener rather than direct invocation. */
    private final KafkaTemplate<String, String> kafka;

    /** Asserts committed state independently of ORM caches. */
    private final JdbcTemplate jdbc;

    /** Reads the real payload fixtures. */
    private final ObjectMapper mapper;

    /** Mutable kill switch exercised without rebuilding the application. */
    private final CourseAuditProperties auditProperties;

    /** Independent lifecycle switch. */
    private final SurveyIngestionProperties ingestionProperties;

    /** Only the remote name boundary is mocked. */
    @MockitoBean
    private CourseAuditNameResolver names;

    /** Injects a failure after real projection writes to prove rollback. */
    @MockitoSpyBean
    private CourseAuditProjector projector;

    /** Connects the real production consumer to both containers.
     * @param registry Spring test settings
     */
    @DynamicPropertySource
    static void containers(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.kafka.listener.auto-startup", () -> "true");
        registry.add("spring.kafka.consumer.auto-offset-reset", () -> "earliest");
        registry.add("spring.kafka.producer.key-serializer", StringSerializer.class::getName);
        registry.add("spring.kafka.producer.value-serializer", StringSerializer.class::getName);
        registry.add("audit.course-events.enabled", () -> "true");
        registry.add("reporting.ingestion.t02-cohort-archived-enabled", () -> "false");
    }

    /** Each test waits for completion before shared state is reset. */
    @BeforeEach
    void cleanState() {
        jdbc.execute("ALTER TABLE administration.audit_entry DISABLE TRIGGER trg_audit_entry_append_only_truncate");
        try {
            jdbc.execute("TRUNCATE TABLE administration.audit_entry, reporting.processed_event, "
                    + "reporting.ingested_event, reporting.ingestion_counter, reporting.ingestion_failure, "
                    + "reporting.cohort_academic_outcome, reporting.course_organization, reporting.organization_status");
        } finally {
            jdbc.execute("ALTER TABLE administration.audit_entry ENABLE TRIGGER trg_audit_entry_append_only_truncate");
        }
        jdbc.update("INSERT INTO reporting.organization_status (organization_id, status, event_timestamp) "
                + "VALUES (?, 'ACTIVE', now())", ORGANIZATION);
        auditProperties.setEnabled(true);
        ingestionProperties.setT02CohortArchivedEnabled(false);
        when(names.resolve(any(), any(), any(), any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return CourseAuditNames.builder().courseName("Java")
                    .actorName("Author").professorName("Professor").build();
        });
    }

    /** All supported payload contracts cross the real listener boundary. */
    @ParameterizedTest
    @ValueSource(strings = {"cohort-activated", "cohort-archived", "professor-assigned",
            "professor-unassigned", "ai-toggled"})
    @DisplayName("Each supported action commits audit, marker and ingestion history")
    void onCourseEvent_supportedFixture_commitsAudit(String fixture) throws IOException {
        // GIVEN
        ObjectNode event = fixture(fixture);
        // WHEN
        publish(COHORT, event);
        // THEN
        awaitAudit(event);
        assertThat(count("reporting.ingested_event", "event_id", id(event))).isEqualTo(1);
        assertThat(marker(AUDIT_CONSUMER, event)).isEqualTo(1);
        assertThat(counter("events_processed")).isEqualTo(1);
    }

    /** Redelivery is checked with both lifecycle flag positions. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("Redelivery stores one row and counts one duplicate")
    void onCourseEvent_redelivery_countsDuplicateOnce(boolean countsEnabled) throws IOException {
        // GIVEN
        ingestionProperties.setT02CohortArchivedEnabled(countsEnabled);
        ObjectNode event = fixture("cohort-archived");
        publish(COHORT, event);
        awaitAudit(event);
        // WHEN
        publish(COHORT, event);
        // THEN
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(counter("duplicates_discarded")).isEqualTo(1));
        assertThat(count("administration.audit_entry", "source_event_id", id(event))).isEqualTo(1);
        assertThat(counter("events_processed")).isEqualTo(1);
        verify(names, times(1)).resolve(any(), any(), any(), any());
    }

    /** Counts remain independently replayable while disabled. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("Archive audit is independent of the final counts flag")
    void onCourseEvent_archivedFlag_projectsIndependently(boolean countsEnabled) throws IOException {
        // GIVEN
        ingestionProperties.setT02CohortArchivedEnabled(countsEnabled);
        ObjectNode event = fixture("cohort-archived");
        // WHEN
        publish(COHORT, event);
        // THEN
        awaitAudit(event);
        assertThat(count("reporting.cohort_academic_outcome", "course_id", COHORT))
                .isEqualTo(countsEnabled ? 1 : 0);
        assertThat(marker(CourseEventConsumer.CONSUMER_NAME, event)).isEqualTo(countsEnabled ? 1 : 0);
    }

    /** Audit validation failures do not discard valid archived counts.
     * @param field malformed audit-only field
     * @throws IOException if the fixture cannot be read
     */
    @ParameterizedTest
    @ValueSource(strings = {"actor_id", "archived_at"})
    @DisplayName("Invalid archive audit fields preserve lifecycle counts without DLT")
    void onCourseEvent_invalidArchivedAudit_keepsCounts(String field) throws IOException {
        // GIVEN
        ingestionProperties.setT02CohortArchivedEnabled(true);
        ObjectNode event = fixture("cohort-archived");
        event.remove("timestamp");
        ((ObjectNode) event.path("payload")).put(field, "invalid");
        // WHEN
        publish(COHORT, event);
        // THEN
        awaitLifecycle(event);
        assertNoProjection(event);
        assertThat(count("reporting.cohort_academic_outcome", "course_id", COHORT)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT dead_lettered FROM reporting.ingestion_failure "
                + "WHERE event_id = ? AND reason_code = 'INVALID_PAYLOAD'", Boolean.class, id(event))).isFalse();
        verifyNoInteractions(names);
    }

    /** Trusted organization gates must precede all persistent projection. */
    @ParameterizedTest
    @ValueSource(strings = {"missing", "unknown", "suspended", "header-conflict", "owner-conflict"})
    @DisplayName("Invalid organization context dead-letters without audit")
    void onCourseEvent_invalidOrganization_rejectsBeforeProjection(String scenario) throws IOException {
        // GIVEN
        ObjectNode event = fixture("cohort-activated");
        ProducerRecord<String, String> record;
        if ("missing".equals(scenario)) {
            event.remove("organization_id");
        } else if ("unknown".equals(scenario)) {
            event.put("organization_id", UUID.randomUUID().toString());
        } else if ("suspended".equals(scenario)) {
            jdbc.update("UPDATE reporting.organization_status SET status = 'SUSPENDED' WHERE organization_id = ?", ORGANIZATION);
        } else if ("owner-conflict".equals(scenario)) {
            jdbc.update("INSERT INTO reporting.course_organization (course_id, organization_id) VALUES (?, ?)",
                    COHORT, UUID.randomUUID());
        }
        record = new ProducerRecord<>(TOPIC, COHORT, event.toString());
        if ("header-conflict".equals(scenario)) {
            record.headers().add("organization_id", UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        }
        // WHEN
        kafka.send(record).join();
        // THEN
        awaitFailure(event, "ORGANIZATION_MISMATCH");
        assertNoProjection(event);
        assertDlt(event.toString());
        verifyNoInteractions(names);
    }

    /** Header-only organization resolution is supported by the audit adapter. */
    @Test
    @DisplayName("A trusted organization header is passed into audit parsing")
    void onCourseEvent_headerOnlyOrganization_projects() throws IOException {
        // GIVEN
        ObjectNode event = fixture("cohort-activated");
        event.remove("organization_id");
        ProducerRecord<String, String> record = new ProducerRecord<>(TOPIC, COHORT, event.toString());
        record.headers().add("organization_id", ORGANIZATION.toString().getBytes(StandardCharsets.UTF_8));
        // WHEN
        kafka.send(record).join();
        // THEN
        awaitAudit(event);
    }

    /** Invalid supported payloads never reserve either processing identity. */
    @ParameterizedTest
    @ValueSource(strings = {"invalid-actor", "missing-cohort", "invalid-ai"})
    @DisplayName("Malformed audit payloads reach the real DLT without reserving ids")
    void onCourseEvent_malformedFixture_deadLetters(String fixture) throws IOException {
        // GIVEN
        ObjectNode event = fixture(fixture);
        // WHEN
        publish(COHORT, event);
        // THEN
        awaitFailure(event, "INVALID_PAYLOAD");
        assertNoProjection(event);
        assertDlt(event.toString());
    }

    /** A valid payload cannot redirect the ownership-checked Kafka key. */
    @Test
    @DisplayName("A different Kafka key dead-letters a valid audit payload")
    void onCourseEvent_keyMismatch_deadLetters() throws IOException {
        // GIVEN
        ObjectNode event = fixture("cohort-activated");
        // WHEN
        publish(UUID.randomUUID().toString(), event);
        // THEN
        awaitFailure(event, "ORGANIZATION_MISMATCH");
        assertNoProjection(event);
        assertDlt(event.toString());
    }

    /** Invalid JSON follows the existing envelope rejection path. */
    @Test
    @DisplayName("Malformed JSON reaches the DLT without an audit row")
    void onCourseEvent_malformedEnvelope_deadLetters() throws IOException {
        // GIVEN
        String raw = new ClassPathResource("events/courses/malformed-json.json").getContentAsString(StandardCharsets.UTF_8);
        // WHEN
        kafka.send(TOPIC, COHORT, raw).join();
        // THEN
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM reporting.ingestion_failure WHERE reason_code = 'MALFORMED_ENVELOPE'",
                Integer.class)).isEqualTo(1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM administration.audit_entry", Integer.class)).isZero();
        assertDlt(raw);
    }

    /** Exceptions after audit writes roll back all four listener deliveries. */
    @Test
    @DisplayName("Projection failure retries, rolls back, dead-letters and can recover")
    void onCourseEvent_projectionFails_retriesThenDeadLetters() throws IOException {
        // GIVEN
        ObjectNode event = fixture("cohort-activated");
        CourseAuditProjector target = AopTestUtils.getUltimateTargetObject(projector);
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("Projection unavailable");
        }).when(target).project(any(CourseAuditEvent.class), anyString(), any(UUID.class), any(CourseAuditNames.class));
        // WHEN
        publish(COHORT, event);
        // THEN
        awaitFailure(event, "PROCESSING_ERROR");
        assertNoProjection(event);
        assertThat(count("reporting.ingested_event", "event_id", id(event))).isZero();
        assertThat(jdbc.queryForObject("SELECT attempts FROM reporting.ingestion_failure WHERE event_id = ?",
                Integer.class, id(event))).isEqualTo(DELIVERIES);
        verify(target, times(DELIVERIES)).project(any(), anyString(), any(), any());
        assertDlt(event.toString());
        doCallRealMethod().when(target).project(any(), anyString(), any(), any());
        publish(COHORT, event);
        awaitAudit(event);
    }

    /** Isolated archive audit projection failures cannot roll back or dead-letter valid counts. */
    @Test
    @DisplayName("Archive with counts commits lifecycle data when isolated audit projection fails")
    void onCourseEvent_cohortArchivedWithCounts_isolatesAuditFailure() throws IOException {
        // GIVEN
        ingestionProperties.setT02CohortArchivedEnabled(true);
        ObjectNode event = fixture("cohort-archived");
        CourseAuditProjector target = AopTestUtils.getUltimateTargetObject(projector);
        doAnswer(invocation -> {
            throw new IllegalStateException("Audit storage unavailable");
        }).when(target).project(any(CourseAuditEvent.class), anyString(), any(UUID.class), any(CourseAuditNames.class));
        try {
            // WHEN
            publish(COHORT, event);
            // THEN
            awaitLifecycle(event);
            await().atMost(TIMEOUT).untilAsserted(() -> assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM reporting.ingestion_failure WHERE event_id = ? "
                            + "AND reason_code = 'PROCESSING_ERROR' AND dead_lettered = FALSE",
                    Integer.class, id(event))).isEqualTo(1));
            assertNoProjection(event);
            assertThat(count("reporting.cohort_academic_outcome", "course_id", COHORT)).isEqualTo(1);
            assertThat(counter("events_processed")).isEqualTo(1);
            assertThat(counter("dead_lettered")).isZero();
        } finally {
            doCallRealMethod().when(target).project(any(), anyString(), any(), any());
        }
    }

    @Test
    @DisplayName("Student enrollment is ingested without creating an audit row")
    void onCourseEvent_studentEnrolled_ingestsWithoutAudit() throws IOException {
        // GIVEN
        ObjectNode event = fixture("student-enrolled");
        String enrollmentId = event.path("payload").path("enrollment_id").asText();
        // WHEN
        publish(enrollmentId, event);
        // THEN
        awaitLifecycle(event);
        assertNoProjection(event);
        verifyNoInteractions(names);
    }

    @Test
    @DisplayName("Course parameter changes are ingested without creating audit rows")
    void onCourseEvent_courseParametersChanged_ingestsWithoutAudit() throws IOException {
        // GIVEN
        ObjectNode event = fixture("cohort-activated");
        event.put("event_type", "COURSE_PARAMETERS_CHANGED");
        // WHEN
        publish(COHORT, event);
        // THEN
        awaitLifecycle(event);
        assertNoProjection(event);
        verifyNoInteractions(names);
    }

    /** The independent kill switch disables audit without disabling ingestion. */
    @Test
    @DisplayName("Disabled audit leaves lifecycle ingestion active")
    void onCourseEvent_auditDisabled_keepsLifecycle() throws IOException {
        // GIVEN
        auditProperties.setEnabled(false);
        ObjectNode event = fixture("cohort-activated");
        // WHEN
        publish(COHORT, event);
        // THEN
        awaitLifecycle(event);
        assertNoProjection(event);
        verifyNoInteractions(names);
    }

    /** Loads a real payload, replacing only its identity for test isolation.
     * @param name fixture basename
     * @return mutable envelope
     * @throws IOException if the committed fixture cannot be read
     */
    private ObjectNode fixture(String name) throws IOException {
        ObjectNode event = (ObjectNode) mapper.readTree(new ClassPathResource(
                "events/courses/" + name + ".json").getContentAsString(StandardCharsets.UTF_8));
        event.put("event_id", UUID.randomUUID().toString());
        return event;
    }

    /** Sends the fixture through Kafka.
     * @param key Kafka partition key required by the event type
     * @param event fixture envelope
     */
    private void publish(String key, ObjectNode event) {
        kafka.send(TOPIC, key, event.toString()).join();
    }

    /** Reads the fixture identity.
     * @param event fixture envelope
     * @return event UUID text
     */
    private String id(ObjectNode event) {
        return event.path("event_id").asText();
    }

    /** Counts committed rows using test-controlled table and column names.
     * @param table fixed table name
     * @param column fixed column name
     * @param value bound identity
     * @return committed row count
     */
    private int count(String table, String column, String value) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE " + column + " = ?", Integer.class, value);
    }

    /** Counts the marker belonging to exactly one logical consumer.
     * @param consumer logical consumer name
     * @param event fixture envelope
     * @return committed marker count
     */
    private int marker(String consumer, ObjectNode event) {
        return jdbc.queryForObject("SELECT count(*) FROM reporting.processed_event WHERE consumer = ? AND event_id = ?",
                Integer.class, consumer, id(event));
    }

    /** Reads the monitor counter.
     * @param column fixed counter column
     * @return current team counter or zero before initialization
     */
    private long counter(String column) {
        List<Long> values = jdbc.queryForList("SELECT " + column
                + " FROM reporting.ingestion_counter WHERE source_team = 'T02'", Long.class);
        return values.isEmpty() ? 0L : values.getFirst();
    }

    /** Waits until audit and ingestion commit together.
     * @param event accepted fixture
     */
    private void awaitAudit(ObjectNode event) {
        await().atMost(TIMEOUT).untilAsserted(() -> {
            assertThat(count("administration.audit_entry", "source_event_id", id(event))).isEqualTo(1);
            assertThat(count("reporting.ingested_event", "event_id", id(event))).isEqualTo(1);
        });
    }

    /** Waits for lifecycle completion before asserting absent audit rows.
     * @param event accepted fixture
     */
    private void awaitLifecycle(ObjectNode event) {
        await().atMost(TIMEOUT).untilAsserted(() ->
                assertThat(marker(CourseEventConsumer.CONSUMER_NAME, event)).isEqualTo(1));
    }

    /** Waits for durable failure recovery.
     * @param event rejected fixture
     * @param reason expected failure classification
     */
    private void awaitFailure(ObjectNode event, String reason) {
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM reporting.ingestion_failure WHERE event_id = ? AND reason_code = ?",
                Integer.class, id(event), reason)).isEqualTo(1));
        assertThat(marker(CourseEventConsumer.CONSUMER_NAME, event)).isZero();
    }

    /** Asserts rejection did not reserve either logical consumer.
     * @param event rejected or unsupported fixture
     */
    private void assertNoProjection(ObjectNode event) {
        assertThat(count("administration.audit_entry", "source_event_id", id(event))).isZero();
        assertThat(marker(AUDIT_CONSUMER, event)).isZero();
    }

    /** Reads the real DLT, matching the original raw value rather than totals.
     * @param value rejected wire message
     */
    private void assertDlt(String value) {
        Properties properties = new Properties();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, UUID.randomUUID().toString());
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(properties)) {
            List<TopicPartition> partitions = consumer.partitionsFor(TOPIC + ".DLT").stream()
                    .map(info -> new TopicPartition(info.topic(), info.partition())).toList();
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            await().pollInSameThread().atMost(TIMEOUT).until(() -> {
                for (ConsumerRecord<String, String> record : consumer.poll(POLL).records(TOPIC + ".DLT")) {
                    if (value.equals(record.value())) {
                        return true;
                    }
                }
                return false;
            });
        }
    }
}
