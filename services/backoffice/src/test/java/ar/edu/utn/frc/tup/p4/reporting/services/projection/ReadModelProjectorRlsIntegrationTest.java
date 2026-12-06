package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The read model projector on a PostgreSQL where the application user is not
 * a superuser (#311 follow-up). A superuser bypasses the V20 policies, so
 * these tests switch the transaction to a plain role with read and write
 * grants, as an application user without superuser rights would have. The
 * projector runs without a request, so it must apply the platform scope
 * itself: without it, its writes break the policies and its reads see nothing.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("Read model projector under row level security with a non superuser (#311)")
class ReadModelProjectorRlsIntegrationTest {

    private static final String APP_ROLE = "backoffice_app_it";
    private static final String COURSE = "CURS-PROJ-RLS";
    private static final String STUDENT = "s-rls-1";
    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 10, 3, 12, 0, 0, 0, ZoneOffset.UTC);

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private final ReadModelProjector readModelProjector;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate writeTransaction;
    private final TransactionTemplate readOnlyTransaction;

    ReadModelProjectorRlsIntegrationTest(ReadModelProjector readModelProjector, JdbcTemplate jdbcTemplate,
                                         PlatformTransactionManager transactionManager) {
        this.readModelProjector = readModelProjector;
        this.jdbcTemplate = jdbcTemplate;
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction.setReadOnly(true);
    }

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        // The scheduled job would project the test events as the superuser.
        registry.add("reporting.projection.enabled", () -> "false");
    }

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("DO $$ BEGIN "
                + "IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '" + APP_ROLE + "') THEN "
                + "CREATE ROLE " + APP_ROLE + " NOLOGIN NOSUPERUSER NOBYPASSRLS; "
                + "END IF; END $$");
        jdbcTemplate.execute("GRANT USAGE ON SCHEMA reporting, administration TO " + APP_ROLE);
        jdbcTemplate.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES "
                + "IN SCHEMA reporting, administration TO " + APP_ROLE);
        // ingested_event is append-only (V15): only one test adds an event, so
        // resetting the checkpoint is enough to project it.
        jdbcTemplate.update("DELETE FROM reporting.student_activity_summary");
        jdbcTemplate.update("DELETE FROM reporting.student_challenge_outcome");
        jdbcTemplate.update("DELETE FROM reporting.cohort_roster");
        jdbcTemplate.update("UPDATE reporting.projection_checkpoint "
                + "SET last_received_at = TIMESTAMPTZ '1970-01-01 00:00:00+00', "
                + "last_event_row_id = '00000000-0000-0000-0000-000000000000'");
    }

    @Test
    @DisplayName("A challenge batch writes the student's counters and roster entry")
    void projectChallengeBatch_nonSuperuser_writesTheReadModel() {
        // GIVEN: one failed attempt received an hour ago, past the safety lag
        jdbcTemplate.update("INSERT INTO reporting.ingested_event (organization_id, event_id, source_team, topic, "
                        + "event_type, producer, occurred_at, received_at, payload) "
                        + "VALUES (?, 'evt-rls-1', 'T03', 'challenge.events', 'CHALLENGE_COMPLETED', 't03', ?, ?, "
                        + "CAST(? AS jsonb))",
                TestOrganizations.ORGANIZATION_ID, Timestamp.from(NOW.minusHours(1).toInstant()),
                Timestamp.from(NOW.minusHours(1).toInstant()),
                "{\"id_course\":\"" + COURSE + "\",\"id_user\":\"" + STUDENT + "\","
                        + "\"result\":{\"status\":\"DISAPPROVED\",\"completed_at\":\"" + NOW.minusHours(1) + "\"}}");

        // WHEN
        writeTransaction.executeWithoutResult(status -> {
            switchToApplicationRole();
            readModelProjector.projectChallengeBatch(NOW, 10);
        });

        // THEN
        Map<String, Object> summary = jdbcTemplate.queryForMap("SELECT attempts, failed "
                + "FROM reporting.student_activity_summary WHERE course_id = ? AND student_id = ?", COURSE, STUDENT);
        assertEquals(1, ((Number) summary.get("attempts")).intValue());
        assertEquals(1, ((Number) summary.get("failed")).intValue());
        // Only this student's entry: ingested_event keeps the events of the other tests
        assertEquals(1, jdbcTemplate.queryForObject("SELECT count(*) FROM reporting.cohort_roster "
                + "WHERE course_id = ? AND student_id = ?", Integer.class, COURSE, STUDENT));
    }

    @Test
    @DisplayName("A failure with attempts left and a pass settle one approved challenge under RLS (V30)")
    void projectChallengeBatch_retryThenPassNonSuperuser_settlesOneApprovedChallenge() {
        // GIVEN: another student, so the event of the other test does not count here
        String student = "s-rls-2";
        insertAttempt("evt-rls-v30-1", student, "DISAPPROVE", false, NOW.minusHours(2));
        insertAttempt("evt-rls-v30-2", student, "APPROVED", false, NOW.minusHours(1));

        // WHEN
        writeTransaction.executeWithoutResult(status -> {
            switchToApplicationRole();
            readModelProjector.projectChallengeBatch(NOW, 10);
        });

        // THEN: two attempts, one of them failed, and one challenge approved
        Map<String, Object> summary = jdbcTemplate.queryForMap("SELECT attempts, failed, challenges_passed, "
                + "challenges_failed FROM reporting.student_activity_summary WHERE course_id = ? AND student_id = ?",
                COURSE, student);
        assertEquals(2, ((Number) summary.get("attempts")).intValue());
        assertEquals(1, ((Number) summary.get("failed")).intValue());
        assertEquals(1, ((Number) summary.get("challenges_passed")).intValue());
        assertEquals(0, ((Number) summary.get("challenges_failed")).intValue());
        List<String> outcomes = jdbcTemplate.queryForList("SELECT status FROM reporting.student_challenge_outcome "
                + "WHERE course_id = ? AND student_id = ? AND challenge_id = 'ch-rls-1'", String.class,
                COURSE, student);
        assertEquals(List.of("APPROVED"), outcomes);
    }

    @Test
    @DisplayName("A course's risk refresh sees the roster and stores the student's level")
    void recomputeCourseRisk_nonSuperuser_evaluatesTheEnrolledStudent() {
        // GIVEN: enrolled 30 days ago and never active, so the student is RED
        jdbcTemplate.update("INSERT INTO reporting.cohort_roster (organization_id, course_id, student_id, enrolled_at) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, ?)", COURSE, STUDENT, Timestamp.from(NOW.minusDays(30).toInstant()));

        // WHEN
        writeTransaction.executeWithoutResult(status -> {
            switchToApplicationRole();
            readModelProjector.recomputeCourseRisk(COURSE, NOW);
        });

        // THEN
        List<String> levels = jdbcTemplate.queryForList("SELECT risk_level FROM reporting.student_activity_summary "
                + "WHERE course_id = ? AND student_id = ?", String.class, COURSE, STUDENT);
        assertEquals(List.of("RED"), levels);
    }

    @Test
    @DisplayName("The risk refresh lists every course that has a read model")
    void coursesWithReadModel_nonSuperuser_listsEveryCourse() {
        // GIVEN
        jdbcTemplate.update("INSERT INTO reporting.cohort_roster (organization_id, course_id, student_id, enrolled_at) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', ?, ?, ?)", COURSE, STUDENT, Timestamp.from(NOW.minusDays(1).toInstant()));

        // WHEN
        List<String> courses = readOnlyTransaction.execute(status -> {
            switchToApplicationRole();
            return readModelProjector.coursesWithReadModel();
        });

        // THEN
        assertEquals(List.of(COURSE), courses);
    }

    // A closed attempt of challenge ch-rls-1 in the engine format since 2026-10-04.
    private void insertAttempt(String eventId, String student, String status, boolean lastAttempt,
            OffsetDateTime at) {
        jdbcTemplate.update("INSERT INTO reporting.ingested_event (organization_id, event_id, source_team, topic, "
                        + "event_type, producer, occurred_at, received_at, payload) "
                        + "VALUES (?, ?, 'T03', 'challenge.events', 'CHALLENGE_COMPLETED', 't03', ?, ?, "
                        + "CAST(? AS jsonb))",
                TestOrganizations.ORGANIZATION_ID, eventId, Timestamp.from(at.toInstant()),
                Timestamp.from(at.toInstant()),
                "{\"id_course\":\"" + COURSE + "\",\"id_user\":\"" + student + "\",\"challenge_id\":\"ch-rls-1\","
                        + "\"challenge_type\":\"NORMAL\",\"result\":{\"status\":\"" + status + "\","
                        + "\"last_attempt\":" + lastAttempt + ",\"completed_at\":\"" + at + "\"}}");
    }

    private void switchToApplicationRole() {
        jdbcTemplate.execute("SET LOCAL ROLE " + APP_ROLE);
    }

}
