package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.entities.IngestionCounter;
import ar.edu.utn.frc.tup.p4.reporting.repositories.IngestionCounterRepository;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * End to end of the current lives (V51) with a real Kafka and PostgreSQL with
 * row level security: LIFE_CREDITED / LIFE_DEBITED published on
 * accounting.events with the T08 flag on end up as the balance of the student,
 * a duplicate or an older event does not move it, and an unusable payload is
 * dead-lettered without reserving its eventId, so the fixed one is applied.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("accounting.events lives projection end to end (T08, V51)")
class StudentLivesConsumerIntegrationTest {

    private static final String ACCOUNTING_TOPIC = "accounting.events";
    private static final String PRODUCER = "tema-08-accounting-service";
    private static final String COURSE = "11111111-1111-4111-8111-111111111111";
    private static final Duration ACCEPT_TIMEOUT = Duration.ofSeconds(30);

    /** Real PostgreSQL instance, with Flyway and the V20/V51 policies. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Real Kafka broker. */
    @Container
    private static final ConfluentKafkaContainer KAFKA =
            new ConfluentKafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.6.0"));

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final JdbcTemplate jdbcTemplate;
    private final IngestionCounterRepository counterRepository;

    StudentLivesConsumerIntegrationTest(KafkaTemplate<String, String> kafkaTemplate, JdbcTemplate jdbcTemplate,
                                        IngestionCounterRepository counterRepository) {
        this.kafkaTemplate = kafkaTemplate;
        this.jdbcTemplate = jdbcTemplate;
        this.counterRepository = counterRepository;
    }

    @DynamicPropertySource
    static void registerContainerProperties(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.kafka.listener.auto-startup", () -> "true");
        registry.add("spring.kafka.producer.key-serializer", StringSerializer.class::getName);
        registry.add("spring.kafka.producer.value-serializer", StringSerializer.class::getName);
        registry.add("spring.kafka.consumer.auto-offset-reset", () -> "earliest");
        registry.add("ingestion.sources.t08.enabled", () -> "true");
    }

    @BeforeEach
    void clean() {
        jdbcTemplate.update("DELETE FROM reporting.student_lives_balance");
        // The consumer resolves the organization of an event from the course it names.
        jdbcTemplate.update("INSERT INTO reporting.course_organization (course_id, organization_id) "
                + "VALUES (?, ?) ON CONFLICT (course_id) DO NOTHING", COURSE, TestOrganizations.ORGANIZATION_ID);
        jdbcTemplate.update("INSERT INTO reporting.organization_status (organization_id, status, event_timestamp) "
                + "VALUES (?, 'ACTIVE', now()) ON CONFLICT (organization_id) DO NOTHING",
                TestOrganizations.ORGANIZATION_ID);
    }

    private void publish(String studentId, String eventId, String eventType, String timestamp, String payload) {
        String value = "{\"event_id\":\"" + eventId + "\",\"event_type\":\"" + eventType + "\","
                + "\"event_version\":1,\"timestamp\":\"" + timestamp + "\",\"producer\":\"" + PRODUCER + "\","
                + "\"organization_id\":\"" + TestOrganizations.ORGANIZATION_ID_VALUE + "\","
                + "\"payload\":" + payload + "}";
        kafkaTemplate.send(ACCOUNTING_TOPIC, studentId + ":" + COURSE, value).join();
    }

    private static String lives(String eventType, String studentId, int currentLives) {
        String delta = "LIFE_CREDITED".equals(eventType) ? "\"lives_awarded\":1" : "\"quantity\":1";
        return "{\"student_id\":\"" + studentId + "\",\"course_id\":\"" + COURSE + "\"," + delta + ","
                + "\"current_lives\":" + currentLives + ",\"movement_type\":\"INITIAL_CREDIT\","
                + "\"source_reference_id\":\"ref\",\"never_lost_a_life\":true}";
    }

    private List<Map<String, Object>> balanceOf(String studentId) {
        return jdbcTemplate.queryForList("SELECT current_lives, source, last_event_id "
                + "FROM reporting.student_lives_balance WHERE course_id = ? AND student_id = ?", COURSE, studentId);
    }

    private long deadLetteredT08() {
        return counterRepository.findById("T08").map(IngestionCounter::getDeadLettered).orElse(0L);
    }

    @Test
    @DisplayName("A credit, a debit, a duplicate and a late older event leave the newest balance")
    void onEconomyTransaction_livesMovements_keepTheNewestBalance() {
        // GIVEN
        String student = "s-" + UUID.randomUUID();
        String initial = UUID.randomUUID().toString();
        String debit = UUID.randomUUID().toString();
        String late = UUID.randomUUID().toString();

        // WHEN
        publish(student, initial, "LIFE_CREDITED", "2026-10-18T12:00:00Z", lives("LIFE_CREDITED", student, 3));
        publish(student, debit, "LIFE_DEBITED", "2026-10-18T12:10:00Z", lives("LIFE_DEBITED", student, 2));
        publish(student, debit, "LIFE_DEBITED", "2026-10-18T12:10:00Z", lives("LIFE_DEBITED", student, 2));
        publish(student, late, "LIFE_CREDITED", "2026-10-18T12:05:00Z", lives("LIFE_CREDITED", student, 4));

        // THEN
        await().atMost(ACCEPT_TIMEOUT).untilAsserted(() ->
                assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.processed_event "
                        + "WHERE event_id = ?", Long.class, late)).isEqualTo(1L));
        List<Map<String, Object>> rows = balanceOf(student);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("current_lives")).isEqualTo(2);
        assertThat(rows.get(0).get("source")).isEqualTo("EVENT");
        assertThat(rows.get(0).get("last_event_id")).isEqualTo(debit);
    }

    @Test
    @DisplayName("An unusable lives event is dead-lettered with its eventId free: the fixed one is applied")
    void onEconomyTransaction_unusableThenFixed_appliesTheFixedOne() {
        // GIVEN
        String student = "s-" + UUID.randomUUID();
        String eventId = UUID.randomUUID().toString();
        long before = deadLetteredT08();
        publish(student, eventId, "LIFE_DEBITED", "2026-10-18T12:00:00Z",
                "{\"student_id\":\"" + student + "\",\"course_id\":\"" + COURSE + "\",\"quantity\":1}");
        await().atMost(ACCEPT_TIMEOUT).untilAsserted(() -> assertThat(deadLetteredT08()).isEqualTo(before + 1));
        assertThat(processedCount(eventId)).isZero();
        assertThat(balanceOf(student)).isEmpty();

        // WHEN
        publish(student, eventId, "LIFE_DEBITED", "2026-10-18T12:00:00Z", lives("LIFE_DEBITED", student, 1));

        // THEN
        await().atMost(ACCEPT_TIMEOUT).untilAsserted(() -> assertThat(balanceOf(student)).hasSize(1));
        assertThat(balanceOf(student).get(0).get("current_lives")).isEqualTo(1);
        assertThat(processedCount(eventId)).isEqualTo(1L);
    }

    @Test
    @DisplayName("A lives event dated beyond the clock tolerance is dead-lettered and writes nothing")
    void onEconomyTransaction_futureTimestamp_deadLetters() {
        // GIVEN
        String student = "s-" + UUID.randomUUID();
        long before = deadLetteredT08();
        String future = Instant.now().plus(Duration.ofDays(1)).toString();

        // WHEN
        publish(student, UUID.randomUUID().toString(), "LIFE_CREDITED", future, lives("LIFE_CREDITED", student, 3));

        // THEN
        await().atMost(ACCEPT_TIMEOUT).untilAsserted(() -> assertThat(deadLetteredT08()).isEqualTo(before + 1));
        assertThat(balanceOf(student)).isEmpty();
    }

    private Long processedCount(String eventId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.processed_event WHERE event_id = ?",
                Long.class, eventId);
    }

    @Test
    @DisplayName("Other accounting events are still stored raw and write no lives")
    void onEconomyTransaction_otherEventType_isStoredRawOnly() {
        // GIVEN
        String student = "s-" + UUID.randomUUID();
        String eventId = UUID.randomUUID().toString();

        // WHEN
        publish(student, eventId, "BALANCE_CREDITED", "2026-10-18T12:00:00Z",
                "{\"student_id\":\"" + student + "\",\"course_id\":\"" + COURSE + "\",\"amount\":100}");

        // THEN
        await().atMost(ACCEPT_TIMEOUT).untilAsserted(() ->
                assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.ingested_event "
                        + "WHERE event_id = ?", Long.class, eventId)).isEqualTo(1L));
        assertThat(balanceOf(student)).isEmpty();
    }
}
