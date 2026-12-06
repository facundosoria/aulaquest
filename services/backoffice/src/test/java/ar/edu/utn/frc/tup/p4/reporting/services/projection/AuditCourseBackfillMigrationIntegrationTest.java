package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.administration.services.audit.CourseAuditNameResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.CourseAuditNames;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEvent;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEventParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.when;

/** Compares historical course projection with the live transactional projector. */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = CourseAuditProjectorIntegrationTest.ProjectionConfiguration.class)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@RequiredArgsConstructor
@DisplayName("Course audit history backfill (V180)")
class AuditCourseBackfillMigrationIntegrationTest {

    /** Isolated PostgreSQL with the real migration chain. */
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    /** Owner of accepted fixtures. */
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    /** Cohort exercising uppercase short codes. */
    private static final String COHORT = "abcdef12-1234-4234-8234-123456789abc";

    /** Explicit author, preferred over assignment aliases. */
    private static final String ACTOR = "22222222-2222-4222-8222-222222222222";

    /** Affected professor, distinct from the author. */
    private static final String PROFESSOR = "33333333-3333-4333-8333-333333333333";

    /** Producer timestamp overrides payload instants. */
    private static final Instant OCCURRED = Instant.parse("2026-11-12T10:00:00Z");

    /** Migration resource also replayed directly. */
    private static final String SCRIPT = "db/migration/V180__audit_course_events_backfill.sql";

    /** Both accepted payload naming conventions. */
    private static final List<Boolean> NAMING_VARIANTS = List.of(false, true);

    /** Tolerance for comparing the database clock to the test clock. */
    private static final long CLOCK_TOLERANCE_SECONDS = 1L;

    /** All supported governance types. */
    private static final List<String> TYPES = List.of("COURSE_COHORT_ACTIVATED", "COURSE_COHORT_ARCHIVED",
            "PROFESSOR_ASSIGNED", "PROFESSOR_UNASSIGNED", "COURSE_COHORT_AI_TOGGLED");

    /** Stored facts and historical assertions. */
    private final JdbcTemplate jdbc;

    /** Owner credentials used by Flyway. */
    private final DataSource dataSource;

    /** Production projection under comparison. */
    private final CourseAuditProjector projector;

    /** Listener-style read-write transaction boundary. */
    private final PlatformTransactionManager transactionManager;

    /** Historical names are deliberately unavailable. */
    @MockitoBean
    private CourseAuditNameResolver nameResolver;

    /** Starts immediately before the migration under test.
     * @param registry database and projection properties
     */
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "none");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.target", () -> "178");
        registry.add("spring.flyway.schemas", () -> "administration,reporting");
        registry.add("spring.flyway.default-schema", () -> "administration");
        registry.add("audit.course-events.enabled", () -> "true");
    }

    /** Exercises migration, live overlap and actual SQL replay together.
     * @throws Exception if serialization or database execution fails
     */
    @Test
    @DisplayName("Snake and legacy facts match live rows, skip malformed rows and never duplicate")
    void migrate_historicalEvents_matchesLiveAndRemainsIdempotent() throws Exception {
        // GIVEN
        when(nameResolver.resolve(any(), any(), nullable(String.class), nullable(String.class)))
                .thenReturn(CourseAuditNames.builder().build());
        ObjectMapper mapper = new ObjectMapper();
        CourseAuditEventParser parser = new CourseAuditEventParser(mapper);
        List<CourseAuditEvent> events = new ArrayList<>();
        for (String type : TYPES) {
            for (boolean legacy : NAMING_VARIANTS) {
                String eventId = UUID.randomUUID().toString();
                Map<String, Object> payload = payload(type, legacy);
                insert(eventId, type, "courses.events", "T02", mapper.writeValueAsString(payload));
                CourseAuditEvent event = parser.parse(mapper.writeValueAsString(Map.of(
                        "event_id", eventId, "event_type", type, "organization_id", ORGANIZATION.toString(),
                        "timestamp", OCCURRED.toString(), "payload", payload))).getEvent();
                assertThat(event).isNotNull();
                events.add(event);
                project(event);
            }
        }
        List<Map<String, Object>> expected = rows();
        assertThat(expected).hasSize(TYPES.size() * NAMING_VARIANTS.size());
        assertSnapshots();
        truncateAuditEntry("administration.audit_entry, reporting.processed_event");
        project(events.getFirst());
        UUID overlapId = jdbc.queryForObject("SELECT id FROM administration.audit_entry", UUID.class);
        malformedAndExcluded(mapper);
        // WHEN
        flyway().migrate();
        // THEN
        assertThat(rows()).containsExactlyElementsOf(expected);
        assertThat(jdbc.queryForObject("SELECT id FROM administration.audit_entry WHERE source_event_id = ?",
                UUID.class, events.getFirst().getEventId().toString())).isEqualTo(overlapId);
        assertSnapshots();
        replay();
        assertThat(rows()).containsExactlyElementsOf(expected);
        assertThat(flyway().migrate().migrationsExecuted).isZero();
        assertProfessorAliases(mapper);
        assertLegacyTimestampFallbacks();
    }

    /** Builds one real payload with either spelling convention.
     * @param type governance action
     * @param legacy whether camelCase keys are required
     * @return mutable fixture for this event
     */
    private static Map<String, Object> payload(String type, boolean legacy) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("course_cohort_id", COHORT);
        switch (type) {
            case "COURSE_COHORT_ACTIVATED" -> {
                values.put("actor_id", ACTOR);
                values.put("start_date", "2026-03-01");
                values.put("end_date", "2026-11-30");
            }
            case "COURSE_COHORT_ARCHIVED" -> {
                values.put("actor_id", null);
                values.put("archived_at", "2026-11-11T12:00:00Z");
            }
            case "PROFESSOR_ASSIGNED" -> {
                values.put("professor_id", PROFESSOR);
                values.put("user_id", PROFESSOR);
                values.put("actor_id", ACTOR);
                values.put("assigned_by_user_id", PROFESSOR);
                values.put("role", "GESTOR");
                values.put("assigned_at", "2026-11-11T12:00:00Z");
            }
            case "PROFESSOR_UNASSIGNED" -> {
                values.put("professor_id", PROFESSOR);
                values.put("unassigned_by_user_id", ACTOR);
                values.put("unassigned_at", "2026-11-11T12:00:00Z");
            }
            default -> {
                values.put("ai_enabled", legacy);
                values.put("changed_at", "2026-11-11T12:00:00Z");
            }
        }
        if (!legacy) {
            return values;
        }
        Map<String, Object> camel = new LinkedHashMap<>();
        values.forEach((key, value) -> camel.put(camelCase(key), value));
        return camel;
    }

    /** Converts fixture keys without changing values.
     * @param key snake_case key
     * @return legacy camelCase key
     */
    private static String camelCase(String key) {
        StringBuilder result = new StringBuilder();
        boolean upper = false;
        for (char character : key.toCharArray()) {
            if (character == '_') {
                upper = true;
            } else {
                result.append(upper ? Character.toUpperCase(character) : character);
                upper = false;
            }
        }
        return result.toString();
    }

    /** Loads corrupt and out-of-scope records.
     * @param mapper fixture codec
     * @throws Exception if serialization or insertion fails
     */
    private void malformedAndExcluded(ObjectMapper mapper) throws Exception {
        for (Map<String, Object> invalid : List.of(
                Map.<String, Object>of("course_cohort_id", "not-a-uuid"),
                Map.<String, Object>of("course_cohort_id", COHORT, "actor_id", "bad"),
                Map.<String, Object>of("course_cohort_id", COHORT, "ai_enabled", "true"),
                Map.<String, Object>of("course_cohort_id", COHORT, "ai_enabled", true, "course_base_id", "bad"))) {
            insert(UUID.randomUUID().toString(), "COURSE_COHORT_AI_TOGGLED", "courses.events", "T02",
                    mapper.writeValueAsString(invalid));
        }
        for (String json : List.of("null", "[]", "{}")) {
            insert(UUID.randomUUID().toString(), "PROFESSOR_ASSIGNED", "courses.events", "T02", json);
        }
        Map<String, Object> invalidProfessor = payload("PROFESSOR_ASSIGNED", false);
        invalidProfessor.put("professor_id", "bad");
        insert(UUID.randomUUID().toString(), "PROFESSOR_ASSIGNED", "courses.events", "T02",
                mapper.writeValueAsString(invalidProfessor));
        Map<String, Object> missingRole = payload("PROFESSOR_ASSIGNED", false);
        missingRole.remove("role");
        insert(UUID.randomUUID().toString(), "PROFESSOR_ASSIGNED", "courses.events", "T02",
                mapper.writeValueAsString(missingRole));
        String valid = mapper.writeValueAsString(payload(TYPES.getFirst(), false));
        insert(UUID.randomUUID().toString(), TYPES.getFirst(), "other.events", "T02", valid);
        insert(UUID.randomUUID().toString(), TYPES.getFirst(), "courses.events", "T03", valid);
        insert(UUID.randomUUID().toString(), "COURSE_CREATED", "courses.events", "T02", valid);
    }

    /** Persists payloads, not envelopes, as IngestionRecorder does.
     * @param eventId source identity
     * @param type source action
     * @param topic source topic
     * @param team source team
     * @param json raw payload JSON
     */
    private void insert(String eventId, String type, String topic, String team, String json) {
        jdbc.update("INSERT INTO reporting.ingested_event "
                + "(event_id, source_team, topic, event_type, producer, occurred_at, organization_id, payload) "
                + "VALUES (?, ?, ?, ?, 'course-service', ?, ?, ?::jsonb)",
                eventId, team, topic, type, Timestamp.from(OCCURRED), ORGANIZATION, json);
    }

    /** Executes the live path before the historical migration.
     * @param event validated event
     */
    private void project(CourseAuditEvent event) {
        CourseAuditNames names = nameResolver.resolve(ORGANIZATION, event.getCohortId(),
                event.getActorId(), event.getProfessorId());
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                assertThat(projector.project(event, event.getEventId().toString(), ORGANIZATION, names))
                        .isEqualTo(CourseAuditProjectionOutcome.RECORDED));
    }

    /** Reads every mapped column except generated row identity.
     * @return historical rows sorted by source identity
     */
    private List<Map<String, Object>> rows() {
        return jdbc.queryForList("SELECT organization_id, occurred_at, event_type, entity_type, entity_key, "
                + "entity_label, course_id, actor_id, actor_name, actor_kind, actor_role, old_value::text, "
                + "new_value::text, reason, correlation_id, source, source_event_id "
                + "FROM administration.audit_entry ORDER BY source_event_id");
    }

    /** Adds explicit contract assertions independent of parity. */
    private void assertSnapshots() {
        assertThat(jdbc.queryForList("SELECT DISTINCT entity_key, entity_label, entity_type, source "
                + "FROM administration.audit_entry")).containsExactly(Map.of("entity_key", "COH-ABCDEF12",
                        "entity_label", "COH-ABCDEF12", "entity_type", "COURSE_COHORT", "source", "course-service"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM administration.audit_entry "
                + "WHERE actor_name IS NOT NULL OR actor_role IS NOT NULL OR reason IS NOT NULL "
                + "OR correlation_id IS NOT NULL", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT bool_and(old_value IS NOT NULL AND new_value IS NULL "
                + "AND old_value->>'professor_id' = ? AND old_value->'professor_name' = 'null'::jsonb) "
                + "FROM administration.audit_entry WHERE event_type = 'PROFESSOR_UNASSIGNED'",
                Boolean.class, PROFESSOR)).isTrue();
        assertThat(jdbc.queryForObject("SELECT bool_and(actor_id = ? AND actor_kind = 'PERSON') "
                + "FROM administration.audit_entry WHERE event_type = 'PROFESSOR_ASSIGNED'",
                Boolean.class, ACTOR)).isTrue();
        assertThat(jdbc.queryForObject("SELECT bool_and(actor_id IS NULL AND actor_kind = 'SYSTEM') "
                + "FROM administration.audit_entry WHERE event_type = 'COURSE_COHORT_AI_TOGGLED'",
                Boolean.class)).isTrue();
    }

    /** Uses the same owner and history table as application Flyway.
     * @return migration runner targeted at this work unit
     */
    private Flyway flyway() {
        return Flyway.configure().dataSource(dataSource).schemas("administration", "reporting")
                .defaultSchema("administration").locations("classpath:db/migration").target("180").load();
    }

    /** Legacy professor aliases are supported independently of parser parity.
     * @param mapper payload codec
     * @throws Exception if serialization or replay fails
     */
    private void assertProfessorAliases(ObjectMapper mapper) throws Exception {
        for (boolean legacy : NAMING_VARIANTS) {
            String eventId = UUID.randomUUID().toString();
            Map<String, Object> values = payload("PROFESSOR_ASSIGNED", legacy);
            values.remove(legacy ? "professorId" : "professor_id");
            values.remove(legacy ? "actorId" : "actor_id");
            insert(eventId, "PROFESSOR_ASSIGNED", "courses.events", "T02", mapper.writeValueAsString(values));
            replay();
            assertThat(jdbc.queryForMap("SELECT actor_id, actor_kind, new_value->>'professor_id' AS professor "
                    + "FROM administration.audit_entry WHERE source_event_id = ?", eventId))
                    .isEqualTo(Map.of("actor_id", PROFESSOR, "actor_kind", "PERSON", "professor", PROFESSOR));
        }
    }

    /** Exercises otherwise unreachable fallbacks in a legacy nullable schema.
     * @throws SQLException if replay fails
     */
    private void assertLegacyTimestampFallbacks() throws SQLException {
        truncateAuditEntry("reporting.ingested_event, administration.audit_entry");
        jdbc.execute("ALTER TABLE reporting.ingested_event ALTER COLUMN occurred_at DROP NOT NULL");
        try {
            Instant before = Instant.now().minusSeconds(CLOCK_TOLERANCE_SECONDS);
            for (String instant : List.of("2026-11-12T10:00:00Z", "2026-02-30T10:00:00Z",
                    "2026-11-12T99:00:00Z", "2026-11-12T10:00:00+99:00", "not-an-instant")) {
                insertNullableTimestamp("{\"courseCohortId\":\"" + COHORT
                        + "\",\"aiEnabled\":true,\"changedAt\":\"" + instant + "\"}");
            }
            insertNullableTimestamp("{\"course_cohort_id\":\"" + COHORT + "\",\"ai_enabled\":false}");
            replay();
            assertThat(jdbc.queryForList("SELECT occurred_at FROM administration.audit_entry "
                    + "WHERE new_value->>'ai_enabled' = 'true'", Timestamp.class))
                    .containsExactly(Timestamp.from(OCCURRED));
            assertThat(jdbc.queryForObject("SELECT occurred_at FROM administration.audit_entry "
                    + "WHERE new_value->>'ai_enabled' = 'false'", Timestamp.class).toInstant())
                    .isBetween(before, Instant.now().plusSeconds(CLOCK_TOLERANCE_SECONDS));
        } finally {
            jdbc.execute("TRUNCATE reporting.ingested_event");
            jdbc.execute("ALTER TABLE reporting.ingested_event ALTER COLUMN occurred_at SET NOT NULL");
        }
    }

    /** Seeds a legacy row without the stored envelope timestamp.
     * @param json payload with an optional fallback instant
     */
    private void insertNullableTimestamp(String json) {
        jdbc.update("INSERT INTO reporting.ingested_event "
                + "(event_id, source_team, topic, event_type, producer, occurred_at, organization_id, payload) "
                + "VALUES (?, 'T02', 'courses.events', 'COURSE_COHORT_AI_TOGGLED', 'course-service', NULL, ?, ?::jsonb)",
                UUID.randomUUID().toString(), ORGANIZATION, json);
    }

    /** Truncates tables including append-only audit_entry inside test setup.
     * @param tables comma-separated table names
     */
    private void truncateAuditEntry(String tables) {
        jdbc.execute("ALTER TABLE administration.audit_entry DISABLE TRIGGER trg_audit_entry_append_only_truncate");
        try {
            jdbc.execute("TRUNCATE " + tables);
        } finally {
            jdbc.execute("ALTER TABLE administration.audit_entry ENABLE TRIGGER trg_audit_entry_append_only_truncate");
        }
    }

    /** Re-executes SQL rather than only checking Flyway's applied history.
     * @throws SQLException if the script fails
     */
    private void replay() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new EncodedResource(new ClassPathResource(SCRIPT)), false, false,
                    ScriptUtils.DEFAULT_COMMENT_PREFIX, ScriptUtils.EOF_STATEMENT_SEPARATOR,
                    ScriptUtils.DEFAULT_BLOCK_COMMENT_START_DELIMITER,
                    ScriptUtils.DEFAULT_BLOCK_COMMENT_END_DELIMITER);
        }
    }
}
