package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.services.DomainEventOutbox;
import ar.edu.utn.frc.tup.p4.reporting.services.StudentRiskRecomputationService;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/**
 * HU12 alert on a real PostgreSQL (#315): STUDENT_AT_HIGH_RISK goes to the
 * outbox only when a student moves into RED, once per transition, in the
 * same transaction as the recomputation. StudentRiskRecomputationServiceImplTest
 * covers the branches with mocks; this suite proves the rows actually written.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("High risk alert on PostgreSQL (HU12 #315)")
class StudentRiskAlertIntegrationTest {

    private static final String COURSE = "CURS-A";
    // Canonical UUID: the recomputation skips STUDENT_AT_HIGH_RISK for a student id that is not one.
    private static final String STUDENT = "22222222-2222-4222-8222-222222222222";
    private static final String EVENT_TYPE = "STUDENT_AT_HIGH_RISK";
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-10-03T12:00:00Z");
    private static final List<String> PERSONAL_FIELDS =
            List.of("email", "name", "fullName", "firstName", "lastName", "username");

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** The real outbox, watched so one test can make it fail. */
    @MockitoSpyBean
    private DomainEventOutbox domainEventOutbox;

    private final StudentRiskRecomputationService recomputationService;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    StudentRiskAlertIntegrationTest(StudentRiskRecomputationService recomputationService,
                                    JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.recomputationService = recomputationService;
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
    }

    @BeforeEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM administration.outbox_message WHERE event_type = ?", EVENT_TYPE);
        jdbcTemplate.update("DELETE FROM reporting.student_activity_summary");
        jdbcTemplate.update("DELETE FROM reporting.cohort_roster");
        jdbcTemplate.update("INSERT INTO reporting.cohort_roster (organization_id, course_id, student_id, enrolled_at) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, ?)", COURSE, STUDENT, Timestamp.from(NOW.minusDays(30).toInstant()));
    }

    @AfterEach
    void resetOutboxSpy() {
        DomainEventOutbox outboxSpy = AopTestUtils.getUltimateTargetObject(domainEventOutbox);
        Mockito.reset(outboxSpy);
    }

    @Test
    @DisplayName("Moving from GREEN to RED writes one alert for notifications.events, keyed by student")
    void recomputeStudentRisk_greenToRed_appendsOneHighRiskEvent() throws Exception {
        // GIVEN: evaluated GREEN, now failing 4 of 5 attempts (80% > 60%)
        insertEvaluatedSummary("GREEN", 1, 4);

        // WHEN
        recomputationService.recomputeStudentRisk(COURSE, STUDENT, NOW);

        // THEN
        assertEquals(1, highRiskEvents());
        Map<String, Object> event = jdbcTemplate.queryForMap("SELECT topic, param_key, aggregate_id, status, "
                + "payload FROM administration.outbox_message WHERE event_type = ?", EVENT_TYPE);
        assertEquals("notifications.events", event.get("topic"));
        assertEquals(STUDENT, event.get("param_key"));
        assertEquals(COURSE + ":" + STUDENT, event.get("aggregate_id"));
        assertEquals("PENDING", event.get("status"));
        JsonNode envelope = objectMapper.readTree((String) event.get("payload"));
        assertEquals(EVENT_TYPE, envelope.path("event_type").asText());
        JsonNode payload = envelope.path("payload");
        assertEquals(COURSE, payload.path("course_id").asText());
        assertEquals(STUDENT, payload.path("student_id").asText());
        // #182: the Kafka key is the recipient the payload names
        assertEquals(payload.path("student_id").asText(), event.get("param_key"));
        assertEquals("HIGH", payload.path("risk_level").asText());
        // #312: IDs without PII. The final field list is coordinated with notifications-service,
        // so this checks that no personal data travels, not the exact field set.
        for (String personalField : PERSONAL_FIELDS) {
            assertFalse(payload.has(personalField), "The alert must not carry " + personalField);
        }
    }

    @Test
    @DisplayName("A student that stays RED does not get a second alert")
    void recomputeStudentRisk_stillRed_doesNotAppendAgain() {
        // GIVEN: the first recomputation already moved the student into RED
        insertEvaluatedSummary("GREEN", 1, 4);
        recomputationService.recomputeStudentRisk(COURSE, STUDENT, NOW);

        // WHEN
        recomputationService.recomputeStudentRisk(COURSE, STUDENT, NOW.plusHours(1));

        // THEN
        assertEquals(1, highRiskEvents());
    }

    @Test
    @DisplayName("Recovering and falling into RED again is a new transition, with its own alert")
    void recomputeStudentRisk_redAgainAfterRecovering_appendsANewEvent() {
        // GIVEN: RED, then recovered to GREEN with 10 of 10 approved
        insertEvaluatedSummary("GREEN", 1, 4);
        recomputationService.recomputeStudentRisk(COURSE, STUDENT, NOW);
        updateMetrics(10, 0);
        recomputationService.recomputeStudentRisk(COURSE, STUDENT, NOW.plusHours(1));
        assertEquals("GREEN", storedRiskLevel());
        updateMetrics(1, 9);

        // WHEN
        recomputationService.recomputeStudentRisk(COURSE, STUDENT, NOW.plusHours(2));

        // THEN
        assertEquals(2, highRiskEvents());
    }

    @Test
    @DisplayName("A first evaluation that already lands in RED is no transition: no alert")
    void recomputeStudentRisk_firstEvaluationAlreadyRed_appendsNothing() {
        // GIVEN: enrolled 30 days ago, never evaluated and without activity (inactivity > 10 days)

        // WHEN
        recomputationService.recomputeStudentRisk(COURSE, STUDENT, NOW);

        // THEN
        assertEquals("RED", storedRiskLevel());
        assertEquals(0, highRiskEvents());
    }

    @Test
    @DisplayName("If the outbox fails, the recomputation rolls back with it (same transaction)")
    void recomputeStudentRisk_outboxFails_rollsBackTheRecomputation() {
        // GIVEN
        insertEvaluatedSummary("GREEN", 1, 4);
        // The spy sits behind the MANDATORY transactional proxy: stub the spy itself,
        // otherwise the stubbing call goes through the proxy and needs a transaction.
        DomainEventOutbox outboxSpy = AopTestUtils.getUltimateTargetObject(domainEventOutbox);
        doThrow(new IllegalStateException("outbox unavailable")).when(outboxSpy).append(any());

        // WHEN
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> recomputationService.recomputeStudentRisk(COURSE, STUDENT, NOW));

        // THEN
        assertEquals("outbox unavailable", failure.getMessage());
        assertEquals("GREEN", storedRiskLevel());
        assertEquals(0, highRiskEvents());
    }

    // passed and failed are settled challenges: the risk rule reads the
    // challenge counters (V30), and the attempt ones match them here.
    private void insertEvaluatedSummary(String riskLevel, int passed, int failed) {
        jdbcTemplate.update("INSERT INTO reporting.student_activity_summary (organization_id, course_id, student_id, "
                        + "last_activity_at, attempts, passed, failed, challenges_passed, challenges_failed, "
                        + "risk_level, risk_computed_at) VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                COURSE, STUDENT, Timestamp.from(NOW.minusDays(1).toInstant()), passed + failed, passed, failed,
                passed, failed, riskLevel, Timestamp.from(NOW.minusDays(1).toInstant()));
    }

    private void updateMetrics(int passed, int failed) {
        jdbcTemplate.update("UPDATE reporting.student_activity_summary SET attempts = ?, passed = ?, failed = ?, "
                        + "challenges_passed = ?, challenges_failed = ? WHERE course_id = ? AND student_id = ?",
                passed + failed, passed, failed, passed, failed, COURSE, STUDENT);
    }

    private String storedRiskLevel() {
        return jdbcTemplate.queryForObject("SELECT risk_level FROM reporting.student_activity_summary "
                + "WHERE course_id = ? AND student_id = ?", String.class, COURSE, STUDENT);
    }

    private int highRiskEvents() {
        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM administration.outbox_message "
                + "WHERE event_type = ? AND aggregate_id = ?", Integer.class, EVENT_TYPE, COURSE + ":" + STUDENT);
        return count == null ? 0 : count;
    }
}
