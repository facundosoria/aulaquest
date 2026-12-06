package ar.edu.utn.frc.tup.p4.migrations;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the real Flyway migrations against a real PostgreSQL. The unit test context uses H2
 * with Flyway disabled, so this is the only test that proves the SQL scripts are valid.
 * It uses the Flyway API directly (no Spring context), so it does not depend on Kafka.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration tests for the Flyway migrations on PostgreSQL")
class FlywayMigrationsIntegrationTest {

    /** Real PostgreSQL instance, same image as the project compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Result of migrating the empty database once for the whole class. */
    private static MigrateResult migrateResult;

    @Test
    @DisplayName("V168 isolates sustained observations by organization and course")
    void migrate_v168_enforcesWindowUniquenessAndOrganizationRls() throws SQLException {
        // GIVEN
        final UUID thresholdId = UUID.randomUUID();
        final UUID organizationId = UUID.randomUUID();
        final UUID otherOrganizationId = UUID.randomUUID();
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO reporting.alert_threshold "
                    + "(id, organization_id, indicator, min_value, enabled, created_at, updated_at) VALUES ('"
                    + thresholdId + "', '" + organizationId + "', 'FAILURE_RATE', 10, true, now(), now())");
            final String insert = "INSERT INTO reporting.alert_breach "
                    + "(id, organization_id, threshold_id, course_id, breach_since, threshold_updated_at) "
                    + "VALUES (gen_random_uuid(), '"
                    + organizationId + "', '" + thresholdId + "', ";
            statement.executeUpdate(insert + "NULL, now(), now())");
            statement.executeUpdate(insert + "'WINDOW-A', now(), now())");
            statement.executeUpdate(insert + "'WINDOW-B', now(), now())");

            // WHEN
            final SQLException duplicate = assertThrows(SQLException.class,
                    () -> statement.executeUpdate(insert + "NULL, now(), now())"));
            final SQLException withoutOrganization = assertThrows(SQLException.class,
                    () -> statement.executeUpdate("INSERT INTO reporting.alert_breach "
                            + "(id, threshold_id, course_id, breach_since, threshold_updated_at) "
                            + "VALUES (gen_random_uuid(), '" + thresholdId + "', 'WINDOW-C', now(), now())"));
            final SQLException withoutConfigurationVersion = assertThrows(SQLException.class,
                    () -> statement.executeUpdate("INSERT INTO reporting.alert_breach "
                            + "(id, organization_id, threshold_id, course_id, breach_since) "
                            + "VALUES (gen_random_uuid(), '" + organizationId + "', '" + thresholdId
                            + "', 'WINDOW-C', now())"));
            statement.execute("SET ROLE backoffice_rls");
            statement.execute("SET app.current_organization = '" + organizationId + "'");
            statement.execute("SET app.current_course = 'WINDOW-A'");
            final List<String> visible = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery(
                    "SELECT coalesce(course_id, 'PLATFORM') FROM reporting.alert_breach ORDER BY 1")) {
                while (rows.next()) {
                    visible.add(rows.getString(1));
                }
            }
            // The read role only gets SELECT: even rows it can see are not writable.
            final SQLException deniedInsert = assertThrows(SQLException.class,
                    () -> statement.executeUpdate(insert + "'WINDOW-D', now(), now())"));
            final SQLException deniedUpdate = assertThrows(SQLException.class,
                    () -> statement.executeUpdate("UPDATE reporting.alert_breach SET breach_since = now()"));
            final SQLException deniedDelete = assertThrows(SQLException.class,
                    () -> statement.executeUpdate("DELETE FROM reporting.alert_breach"));
            statement.execute("SET app.current_organization = '" + otherOrganizationId + "'");
            statement.execute("SET app.current_course = 'ALL'");
            final boolean otherOrganizationSeesRows;
            try (ResultSet rows = statement.executeQuery("SELECT 1 FROM reporting.alert_breach")) {
                otherOrganizationSeesRows = rows.next();
            }
            statement.execute("RESET ROLE");
            statement.executeUpdate("DELETE FROM reporting.alert_threshold WHERE id = '" + thresholdId + "'");

            // THEN
            assertEquals("23505", duplicate.getSQLState());
            assertEquals("23502", withoutOrganization.getSQLState());
            assertEquals("23502", withoutConfigurationVersion.getSQLState());
            assertEquals(List.of("PLATFORM", "WINDOW-A"), visible);
            for (final SQLException denied : List.of(deniedInsert, deniedUpdate, deniedDelete)) {
                assertEquals("42501", denied.getSQLState());
                assertTrue(denied.getMessage().contains("permission denied"), denied.getMessage());
            }
            assertFalse(otherOrganizationSeesRows);
        }
    }

    /** Highest declared versioned migration script discovered dynamically. */
    private static String latestDeclaredVersion;

    /**
     * Applies every migration with the same schemas as the application configuration.
     */
    @BeforeAll
    static void migrate() {
        Flyway flyway = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("administration", "reporting")
                .defaultSchema("administration")
                .locations("classpath:db/migration")
                .load();
        migrateResult = flyway.migrate();
        latestDeclaredVersion = Arrays.stream(flyway.info().all())
                .map(MigrationInfo::getVersion)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .map(MigrationVersion::getVersion)
                .orElseThrow();
    }

    @Test
    @DisplayName("Every migration applies on an empty database up to the latest script")
    void migrate_onEmptyDatabase_appliesEveryMigrationToLatest() {
        // GIVEN: the empty database was migrated in @BeforeAll

        // WHEN: nothing else to run, the migration is the action under test

        // THEN
        assertTrue(migrateResult.success);
        assertEquals(latestDeclaredVersion, migrateResult.targetSchemaVersion);
    }

    @Test
    @DisplayName("V155 rejects a recovered failure without its recovery instant and a stage outside the list, and accepts an unscoped mismatch")
    void migrate_v155_ingestionFailureChecksItsStatusAndStage() throws SQLException {
        // GIVEN
        final String insert = "INSERT INTO reporting.ingestion_failure (source_team, topic, kafka_partition, "
                + "kafka_offset, consumer, stage, reason_code, dead_lettered, attempts, status, failed_at, "
                + "recovered_at) VALUES ('T03', 'challenges.events', 0, 1, 'c', '%s', 'MALFORMED_ENVELOPE', "
                + "TRUE, 1, '%s', now(), %s)";
        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            assertEquals(1, statement.executeUpdate(String.format(insert, "ENVELOPE", "FAILED", "NULL")));
            assertThrows(SQLException.class,
                    () -> statement.executeUpdate(String.format(insert, "ENVELOPE", "RECOVERED", "NULL")));
            assertThrows(SQLException.class,
                    () -> statement.executeUpdate(String.format(insert, "QUEUE", "FAILED", "NULL")));
            assertEquals(1, statement.executeUpdate("INSERT INTO reporting.ingestion_failure (source_team, topic, "
                    + "kafka_partition, kafka_offset, consumer, stage, reason_code, dead_lettered, attempts, status, "
                    + "failed_at, organization_id) VALUES ('T03', 'challenges.events', 0, 2, 'c', 'ENVELOPE', "
                    + "'ORGANIZATION_MISMATCH', TRUE, 1, 'FAILED', now(), NULL)"));
            statement.executeUpdate("DELETE FROM reporting.ingestion_failure");
        }
    }

    @Test
    @DisplayName("V156 adds the optional JSONB report definition of the dynamic export jobs")
    void migrate_v156_addsTheNullableJsonbReportDefinitionOfTheExportJobs() throws SQLException {
        // GIVEN
        String columnSql = "SELECT data_type, is_nullable FROM information_schema.columns "
                + "WHERE table_schema = 'reporting' AND table_name = 'export_job' "
                + "AND column_name = 'report_definition'";
        String insertSql = "INSERT INTO reporting.export_job (organization_id, id, requester_id, requester_role, "
                + "export_type, format, status, expires_at, created_at, report_definition) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', gen_random_uuid(), 'admin-v156', 'ADMIN', "
                + "'DYNAMIC_METRICS', 'CSV', 'PENDING', now(), now(), "
                + "'{\"metrics\":[\"APPROVAL_RATE\"],\"from\":\"2026-10-01\",\"to\":\"2026-10-28\"}'::jsonb) "
                + "RETURNING report_definition -> 'metrics' ->> 0 AS metric";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet resultSet = statement.executeQuery(columnSql)) {
                assertTrue(resultSet.next(), "V156 must add reporting.export_job.report_definition");
                assertEquals("jsonb", resultSet.getString("data_type"));
                assertEquals("YES", resultSet.getString("is_nullable"));
            }
            try (ResultSet resultSet = statement.executeQuery(insertSql)) {
                assertTrue(resultSet.next());
                assertEquals("APPROVAL_RATE", resultSet.getString("metric"));
            }
            statement.executeUpdate("DELETE FROM reporting.export_job WHERE requester_id = 'admin-v156'");
        }
    }

    @Test
    @DisplayName("V56 preserves removed alerts and frees their active unique slot")
    void migrate_v56_addsDeletionTimestampAndLiveAlertIndex() throws SQLException {
        // GIVEN
        final String columnSql = "SELECT data_type, is_nullable FROM information_schema.columns "
                + "WHERE table_schema = 'reporting' AND table_name = 'alert' AND column_name = 'deleted_at'";
        final String indexSql = "SELECT indexdef FROM pg_indexes WHERE schemaname = 'reporting' "
                + "AND indexname = 'ux_alert_active_per_threshold'";
        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet result = statement.executeQuery(columnSql)) {
                assertTrue(result.next());
                assertEquals("timestamp with time zone", result.getString("data_type"));
                assertEquals("YES", result.getString("is_nullable"));
            }
            try (ResultSet result = statement.executeQuery(indexSql)) {
                assertTrue(result.next());
                assertTrue(result.getString("indexdef").contains("deleted_at IS NULL"));
                assertTrue(result.getString("indexdef").contains("ACTIVE"));
            }
        }
    }

    @Test
    @DisplayName("V52 lets Market (T09) declare its catalog with either of its two producer names")
    void migrate_v52_acceptsBothProducerNamesOfMarket() throws SQLException {
        // GIVEN
        String sql = "SELECT producer FROM administration.parameter_catalog_producer "
                + "WHERE owner_microservice = 'T09_MARKET' ORDER BY producer";

        // WHEN
        List<String> producers = new ArrayList<>();
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                producers.add(resultSet.getString("producer"));
            }
        }

        // THEN
        assertEquals(List.of("market-service", "tema-09-market-service"), producers);
    }

    @Test
    @DisplayName("V48 adds the optional JSONB filters column of the export jobs")
    void migrate_v48_addsTheNullableJsonbFiltersOfTheExportJobs() throws SQLException {
        // GIVEN
        String columnSql = "SELECT data_type, is_nullable FROM information_schema.columns "
                + "WHERE table_schema = 'reporting' AND table_name = 'export_job' AND column_name = 'filters'";
        String insertSql = "INSERT INTO reporting.export_job (organization_id, id, requester_id, requester_role, export_type, format, "
                + "status, expires_at, created_at, filters) VALUES ('11111111-1111-4111-8111-111111111111', gen_random_uuid(), 'admin', 'ADMIN', "
                + "'PARAMETERS_AUDIT', 'PDF', 'PENDING', now(), now(), '{\"resource\":\"PAR-13\"}'::jsonb) "
                + "RETURNING filters ->> 'resource' AS resource";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet resultSet = statement.executeQuery(columnSql)) {
                assertTrue(resultSet.next(), "V48 must add reporting.export_job.filters");
                assertEquals("jsonb", resultSet.getString("data_type"));
                assertEquals("YES", resultSet.getString("is_nullable"));
            }
            try (ResultSet resultSet = statement.executeQuery(insertSql)) {
                assertTrue(resultSet.next());
                assertEquals("PAR-13", resultSet.getString("resource"));
            }
            statement.executeUpdate("DELETE FROM reporting.export_job WHERE requester_id = 'admin'");
        }
    }

    @Test
    @DisplayName("V50 adds Accounting (T08) as consumer of PAR-16 and PAR-17 without a new version")
    void migrate_v50_addsAccountingAsConsumerOfPar16AndPar17() throws SQLException {
        // GIVEN
        String sql = "SELECT p.param_key, p.consumers, p.version, p.value::text AS value, "
                + "(SELECT count(*) FROM administration.global_parameter_history h "
                + "WHERE h.param_key = p.param_key) AS history_rows "
                + "FROM administration.global_parameter p "
                + "WHERE p.param_key IN ('PAR-16', 'PAR-17') ORDER BY p.param_key";

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            // THEN
            assertTrue(resultSet.next(), "PAR-16 must exist");
            assertEquals("T01, T08", resultSet.getString("consumers"));
            assertEquals("5", resultSet.getString("value"));
            assertEquals(1, resultSet.getInt("version"), "V50 must not bump the version of PAR-16");
            assertEquals(1, resultSet.getInt("history_rows"), "V50 must not add a history row to PAR-16");

            assertTrue(resultSet.next(), "PAR-17 must exist");
            assertEquals("T01, T08", resultSet.getString("consumers"));
            assertEquals("90", resultSet.getString("value"));
            assertEquals(1, resultSet.getInt("version"), "V50 must not bump the version of PAR-17");
            assertEquals(1, resultSet.getInt("history_rows"), "V50 must not add a history row to PAR-17");
        }
    }

    @Test
    @DisplayName("V43 seeds PAR-27 as a CONFIRMED SYSTEM integer 0..10 for T01, version 1, with its v1 history row")
    void migrate_v43_seedsPar27TrustedDevicesMax() throws SQLException {
        // GIVEN
        String parameterSql = "SELECT p.value::text AS value, p.version, p.status, p.value_type, p.consumers, "
                + "p.parameter_type, "
                + "(SELECT count(*) FROM administration.global_parameter_history h "
                + "WHERE h.param_key = p.param_key AND h.version = 1) AS history_rows "
                + "FROM administration.global_parameter p WHERE p.param_key = 'PAR-27'";
        String definitionSql = "SELECT owner_microservice, parameter_type, value_type, status, "
                + "validation_rules ->> 'min' AS min_val, validation_rules ->> 'max' AS max_val, "
                + "default_value::text AS default_value "
                + "FROM administration.parameter_definition WHERE param_key = 'PAR-27'";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet resultSet = statement.executeQuery(parameterSql)) {
                assertTrue(resultSet.next(), "V43 must seed PAR-27");
                assertEquals("5", resultSet.getString("value"));
                assertEquals(1, resultSet.getInt("version"));
                assertEquals("CONFIRMED", resultSet.getString("status"));
                assertEquals("INTEGER", resultSet.getString("value_type"));
                assertEquals("T01", resultSet.getString("consumers"));
                assertEquals("SYSTEM", resultSet.getString("parameter_type"));
                assertEquals(1, resultSet.getInt("history_rows"), "PAR-27 needs exactly one v1 history row");
            }
            try (ResultSet resultSet = statement.executeQuery(definitionSql)) {
                assertTrue(resultSet.next(), "V43 must define PAR-27");
                assertEquals("T01_USERS", resultSet.getString("owner_microservice"));
                assertEquals("SYSTEM", resultSet.getString("parameter_type"));
                assertEquals("INTEGER", resultSet.getString("value_type"));
                assertEquals("ACTIVE", resultSet.getString("status"));
                assertEquals("0", resultSet.getString("min_val"));
                assertEquals("10", resultSet.getString("max_val"));
                assertEquals("5", resultSet.getString("default_value"));
            }
        }
    }

    @Test
    @DisplayName("V42 evolves SYS-06 institutional domains to JSON array")
    void migrate_v42_evolvesSys06InstitutionalDomainsToJsonArray() throws SQLException {
        // GIVEN
        String sql = "SELECT value, value_type, version, updated_by "
                + "FROM administration.system_setting WHERE setting_key = 'SYS-06'";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            assertTrue(resultSet.next(), "V42 must configure SYS-06");
            assertEquals("[\"institucion.edu\"]", resultSet.getString("value"));
            assertEquals("JSON", resultSet.getString("value_type"));
            assertEquals(1, resultSet.getInt("version"));
        }
    }

    @Test
    @DisplayName("V32 aligns PAR-09 with the ten PRD levels as version 2 and records it in the history")
    void migrate_v32_alignsPar09WithTenPrdLevels() throws SQLException {
        // GIVEN
        String current = "SELECT value ->> 'level_1' AS level_1, value ->> 'level_10' AS level_10, "
                + "(SELECT count(*) FROM jsonb_object_keys(value)) AS total_levels, version "
                + "FROM administration.global_parameter WHERE param_key = 'PAR-09'";
        String history = "SELECT version, reason FROM administration.global_parameter_history "
                + "WHERE param_key = 'PAR-09' ORDER BY version";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet resultSet = statement.executeQuery(current)) {
                assertTrue(resultSet.next(), "PAR-09 must stay seeded");
                assertEquals("0", resultSet.getString("level_1"));
                assertEquals("12000", resultSet.getString("level_10"));
                assertEquals(10, resultSet.getInt("total_levels"));
                assertEquals(2, resultSet.getInt("version"));
            }
            try (ResultSet resultSet = statement.executeQuery(history)) {
                assertTrue(resultSet.next(), "the V2 seed keeps its history row");
                assertEquals(1, resultSet.getInt("version"));
                assertTrue(resultSet.next(), "V32 must record the new version in the history");
                assertEquals(2, resultSet.getInt("version"));
                assertFalse(resultSet.next(), "V32 records exactly one new version");
            }
        }
    }

    @Test
    @DisplayName("V31 renames the PAR-12 keys to snake_case as version 2 and records it in the history")
    void migrate_v31_renamesPar12KeysAsNewVersion() throws SQLException {
        // GIVEN
        String current = "SELECT value ->> 'initial_lives' AS initial_lives, value ->> 'max_lives' AS max_lives, "
                + "value ? 'initialLives' OR value ? 'maxLives' AS has_camel_case, version "
                + "FROM administration.global_parameter WHERE param_key = 'PAR-12'";
        String history = "SELECT version, value ? 'initial_lives' AS snake_case "
                + "FROM administration.global_parameter_history WHERE param_key = 'PAR-12' ORDER BY version";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet resultSet = statement.executeQuery(current)) {
                assertTrue(resultSet.next(), "PAR-12 must stay seeded");
                assertEquals("3", resultSet.getString("initial_lives"));
                assertEquals("3", resultSet.getString("max_lives"));
                assertFalse(resultSet.getBoolean("has_camel_case"), "V31 must drop the camelCase keys");
                assertEquals(2, resultSet.getInt("version"));
            }
            try (ResultSet resultSet = statement.executeQuery(history)) {
                assertTrue(resultSet.next(), "the V24 seed keeps its history row");
                assertEquals(1, resultSet.getInt("version"));
                assertFalse(resultSet.getBoolean("snake_case"), "the history keeps the old value as it was");
                assertTrue(resultSet.next(), "V31 must record the new version in the history");
                assertEquals(2, resultSet.getInt("version"));
                assertTrue(resultSet.getBoolean("snake_case"));
                assertFalse(resultSet.next(), "V31 records exactly one new version");
            }
        }
    }

    @Test
    @DisplayName("V30 creates student_challenge_outcome with forced RLS, its checks, and the challenge counters")
    void migrate_v30_createsChallengeOutcomeWithRlsAndCounters() throws SQLException {
        // GIVEN
        String rls = "SELECT relrowsecurity, relforcerowsecurity FROM pg_class "
                + "WHERE oid = 'reporting.student_challenge_outcome'::regclass";
        String redundantIndex = "SELECT count(*) FROM pg_indexes WHERE schemaname = 'reporting' "
                + "AND indexname = 'idx_challenge_outcome_course_id'";
        String validOutcome = "INSERT INTO reporting.student_challenge_outcome "
                + "(organization_id, course_id, student_id, challenge_id, status) VALUES ('11111111-1111-4111-8111-111111111111', 'c-v30', 'u-1', 'ch-1', 'APPROVED')";
        String unknownStatus = "INSERT INTO reporting.student_challenge_outcome "
                + "(organization_id, course_id, student_id, challenge_id, status) VALUES ('11111111-1111-4111-8111-111111111111', 'c-v30', 'u-1', 'ch-2', 'PENDING')";
        String scopeMarker = "INSERT INTO reporting.student_challenge_outcome "
                + "(organization_id, course_id, student_id, challenge_id, status) VALUES ('11111111-1111-4111-8111-111111111111', 'ALL', 'u-1', 'ch-3', 'FAILED')";
        String summary = "INSERT INTO reporting.student_activity_summary (organization_id, course_id, student_id) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', 'c-v30', 'u-1') RETURNING challenges_passed, challenges_failed";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet resultSet = statement.executeQuery(rls)) {
                assertTrue(resultSet.next());
                assertTrue(resultSet.getBoolean("relrowsecurity"), "V30 must enable RLS");
                assertTrue(resultSet.getBoolean("relforcerowsecurity"), "V30 must force RLS on the owner");
            }
            try (ResultSet resultSet = statement.executeQuery(redundantIndex)) {
                assertTrue(resultSet.next());
                assertEquals(0, resultSet.getInt(1), "the primary key already starts with course_id");
            }
            statement.execute(validOutcome);
            try (ResultSet resultSet = statement.executeQuery(summary)) {
                assertTrue(resultSet.next());
                assertEquals(0, resultSet.getInt("challenges_passed"));
                assertEquals(0, resultSet.getInt("challenges_failed"));
            }
        }
        for (String rejected : List.of(unknownStatus, scopeMarker)) {
            assertThrows(SQLException.class, () -> {
                try (Connection connection = openConnection();
                     Statement statement = connection.createStatement()) {
                    statement.execute(rejected);
                }
            }, rejected);
        }
    }

    @Test
    @DisplayName("V25 creates the export_job table and enforces status and format check constraints")
    void migrate_v25_createsExportJobTableAndConstraints() throws SQLException {
        // GIVEN
        String validInsert = "INSERT INTO reporting.export_job "
                + "(organization_id, id, requester_id, requester_role, export_type, format, status, expires_at, created_at) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', '" + UUID.randomUUID() + "', 'user-1', 'ADMIN', 'COHORT_SUMMARY', 'CSV', 'PENDING', NOW(), NOW())";
        String invalidStatus = "INSERT INTO reporting.export_job "
                + "(organization_id, id, requester_id, requester_role, export_type, format, status, expires_at, created_at) "
                + "VALUES ('11111111-1111-4111-8111-111111111111', '" + UUID.randomUUID() + "', 'user-1', 'ADMIN', 'COHORT_SUMMARY', 'CSV', 'INVALID_STATUS', NOW(), NOW())";

        // WHEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            statement.execute(validInsert);
        }

        // THEN
        assertThrows(SQLException.class, () -> {
            try (Connection connection = openConnection();
                 Statement statement = connection.createStatement()) {
                statement.execute(invalidStatus);
            }
        });
    }

    @Test
    @DisplayName("V26 seeds the challenge and roster projection checkpoints at the beginning")
    void migrate_v26_seedsProjectorCheckpointsAtTheBeginning() throws SQLException {
        // GIVEN
        String sql = "SELECT projector, last_received_at, last_event_row_id FROM reporting.projection_checkpoint "
                + "ORDER BY projector";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            for (String projector : List.of("cohort-read-model", "cohort-roster")) {
                assertTrue(resultSet.next(), "V26 must seed the " + projector + " checkpoint");
                assertEquals(projector, resultSet.getString("projector"));
                assertEquals(0L, resultSet.getTimestamp("last_received_at").getTime());
                assertEquals("00000000-0000-0000-0000-000000000000", resultSet.getString("last_event_row_id"));
            }
            assertFalse(resultSet.next(), "V26 seeds exactly two checkpoints");
        }
    }

    @Test
    @DisplayName("V24 seeds the Skill Hub parameters and renames PAR-14 to average")
    void migrate_v24_seedsSkillHubParameters() throws SQLException {
        // GIVEN
        String sql = "SELECT param_key, value FROM administration.global_parameter "
                + "WHERE param_key IN ('PAR-03', 'PAR-06', 'PAR-07', 'PAR-12', 'PAR-14', 'PAR-24')";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            Map<String, String> values = new HashMap<>();
            while (resultSet.next()) {
                values.put(resultSet.getString("param_key"), resultSet.getString("value"));
            }
            assertEquals(6, values.size(), "V24 must leave every Skill Hub parameter seeded");
            assertEquals("{\"average\": 5, \"dimension\": 10}", values.get("PAR-14"),
                    "PAR-14 must keep the seed numbers under the average key, without promedio");
            assertEquals("T10", getConsumers("PAR-08", connection));
        }
    }

    @Test
    @DisplayName("V166 empties the global PAR-26 value in a new version, without deleting the row")
    void migrate_v166_emptiesGlobalPar26ValueInNewVersion() throws SQLException {
        // GIVEN
        String sql = "SELECT g.value::text AS global_value, g.version AS global_version, "
                + "d.default_value::text AS default_value, "
                + "d.validation_rules ->> 'min_items' AS min_items, d.validation_rules ->> 'rule' AS rule, "
                + "(SELECT count(*) FROM administration.global_parameter_history h "
                + "WHERE h.param_key = d.param_key AND h.version = 1) AS seed_history_rows, "
                + "(SELECT h.value::text FROM administration.global_parameter_history h "
                + "WHERE h.param_key = d.param_key AND h.version = g.version) AS current_history_value "
                + "FROM administration.parameter_definition d "
                + "JOIN administration.global_parameter g ON g.param_key = d.param_key "
                + "WHERE d.param_key = 'PAR-26'";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            assertTrue(resultSet.next(), "PAR-26 must keep its definition and its global row");
            assertEquals("[]", resultSet.getString("global_value"));
            assertEquals(2, resultSet.getInt("global_version"), "the empty list is a new version");
            assertEquals("[]", resultSet.getString("default_value"));
            assertEquals("0", resultSet.getString("min_items"));
            assertEquals("email_domains", resultSet.getString("rule"));
            assertEquals(1, resultSet.getInt("seed_history_rows"), "V34 audit history is retained");
            assertEquals("[]", resultSet.getString("current_history_value"),
                    "the new version has its history row");
        }
    }

    @Test
    @DisplayName("V167 keeps only PAR-10, PAR-11, PAR-23, PAR-24 and PAR-27 as PLATFORM definitions")
    void migrate_v167_classifiesParameterDefinitionScope() throws SQLException {
        // GIVEN
        String sql = "SELECT param_key, scope FROM administration.parameter_definition "
                + "WHERE param_key LIKE 'PAR-%'";

        // WHEN
        Map<String, String> scopes = new HashMap<>();
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                scopes.put(resultSet.getString("param_key"), resultSet.getString("scope"));
            }
        }

        // THEN
        List<String> platformKeys = List.of("PAR-10", "PAR-11", "PAR-23", "PAR-24", "PAR-27");
        assertFalse(scopes.isEmpty(), "the PAR definitions must be seeded");
        for (Map.Entry<String, String> entry : scopes.entrySet()) {
            String expected = platformKeys.contains(entry.getKey()) ? "PLATFORM" : "ORGANIZATION";
            assertEquals(expected, entry.getValue(), "scope of " + entry.getKey());
        }
        assertTrue(scopes.keySet().containsAll(platformKeys), "every platform key must exist");
    }

    @Test
    @DisplayName("V35 creates parameter_definition table and classifies global parameters into COURSE and SYSTEM")
    void migrate_v35_createsParameterDefinitionAndClassifiesParameters() throws SQLException {
        // GIVEN
        String countSql = "SELECT count(*) FROM administration.parameter_definition";
        String courseClassificationSql = "SELECT parameter_type FROM administration.global_parameter WHERE param_key = 'PAR-12'";
        String systemClassificationSql = "SELECT parameter_type FROM administration.parameter_definition WHERE param_key = 'PAR-26'";
        String integerBoundsSql = "SELECT param_key, validation_rules ->> 'min' AS min_val, validation_rules ->> 'max' AS max_val "
                + "FROM administration.parameter_definition "
                + "WHERE param_key IN ('PAR-06', 'PAR-08', 'PAR-13', 'PAR-16', 'PAR-17', 'PAR-18', 'PAR-24')";
        String structuralRulesSql = "SELECT param_key, validation_rules ->> 'rule' AS rule_val "
                + "FROM administration.parameter_definition "
                + "WHERE param_key IN ('PAR-01', 'PAR-02', 'PAR-03', 'PAR-07', 'PAR-09', 'PAR-12', 'PAR-14', 'PAR-26')";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            try (ResultSet rs = statement.executeQuery(countSql)) {
                assertTrue(rs.next());
                assertEquals(25, rs.getInt(1), "V35 backfills 24 parameter definitions and V43 adds PAR-27");
            }
            try (ResultSet rs = statement.executeQuery(courseClassificationSql)) {
                assertTrue(rs.next());
                assertEquals("COURSE", rs.getString(1), "PAR-12 must be classified as COURSE");
            }
            try (ResultSet rs = statement.executeQuery(systemClassificationSql)) {
                assertTrue(rs.next());
                assertEquals("SYSTEM", rs.getString(1), "PAR-26 must be classified as SYSTEM");
            }
            try (ResultSet rs = statement.executeQuery(integerBoundsSql)) {
                int count = 0;
                while (rs.next()) {
                    count++;
                    assertEquals("1", rs.getString("min_val"), "Min must be 1 for " + rs.getString("param_key"));
                    assertEquals("2147483647", rs.getString("max_val"),
                            "Max must be 2147483647 for " + rs.getString("param_key"));
                }
                assertEquals(7, count, "All 7 unconstrained integers must declare max 2147483647");
            }
            try (ResultSet rs = statement.executeQuery(structuralRulesSql)) {
                Map<String, String> rules = new HashMap<>();
                while (rs.next()) {
                    rules.put(rs.getString("param_key"), rs.getString("rule_val"));
                }
                assertEquals("difficulty_xp", rules.get("PAR-01"));
                assertEquals("difficulty_xp", rules.get("PAR-02"));
                assertEquals("catalog_amount", rules.get("PAR-03"));
                assertEquals("catalog_amount", rules.get("PAR-07"));
                assertEquals("level_curve", rules.get("PAR-09"));
                assertEquals("lives", rules.get("PAR-12"));
                assertEquals("tolerance", rules.get("PAR-14"));
                assertEquals("email_domains", rules.get("PAR-26"));
            }
        }
    }

    @Test
    @DisplayName("V157 enforces one integration per organization and one owner per installation")
    void migrate_v157_enforcesUniqueOrganizationAndInstallation() throws SQLException {
        // GIVEN
        String integration = "INSERT INTO administration.git_integration (organization_id, provider, organization, "
                + "api_base_url, installation_id, enabled, status) "
                + "VALUES (?::uuid, 'GITHUB', 'org-a', 'https://api.github.com', ?, true, 'ACTIVE')";

        // WHEN / THEN
        try (Connection connection = openConnection()) {
            try (PreparedStatement first = connection.prepareStatement(integration)) {
                first.setString(1, "11111111-1111-4111-8111-111111111111");
                first.setLong(2, 1L);
                assertEquals(1, first.executeUpdate());
            }
            try (PreparedStatement second = connection.prepareStatement(integration)) {
                second.setString(1, "11111111-1111-4111-8111-111111111111");
                second.setLong(2, 2L);
                SQLException violation = assertThrows(SQLException.class, second::executeUpdate);
                assertEquals("23505", violation.getSQLState(), "organization_id must be unique");
            }
            try (PreparedStatement other = connection.prepareStatement(integration)) {
                other.setString(1, "22222222-2222-4222-8222-222222222222");
                other.setLong(2, 2L);
                assertEquals(1, other.executeUpdate(), "A different organization must be accepted");
            }
            try (PreparedStatement duplicateInstallation = connection.prepareStatement(integration)) {
                duplicateInstallation.setString(1, "33333333-3333-4333-8333-333333333333");
                duplicateInstallation.setLong(2, 1L);
                SQLException violation = assertThrows(SQLException.class, duplicateInstallation::executeUpdate);
                assertEquals("23505", violation.getSQLState(), "installation_id must be unique across organizations");
            }
            try (Statement cleanup = connection.createStatement()) {
                cleanup.executeUpdate("DELETE FROM administration.git_integration");
            }
        }
    }

    @Test
    @DisplayName("V157 removes the singleton scope column and does not seed an integration on an empty database")
    void migrate_v157_removesScopeWithoutSeedingIntegration() throws SQLException {
        // GIVEN
        String columnSql = "SELECT count(*) FROM information_schema.columns "
                + "WHERE table_schema = 'administration' AND table_name = 'git_integration' "
                + "AND column_name = 'scope'";
        String countSql = "SELECT count(*) FROM administration.git_integration";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet columns = statement.executeQuery(columnSql)) {
            assertTrue(columns.next());
            assertEquals(0, columns.getInt(1), "The singleton scope column must be gone");
            try (ResultSet rows = statement.executeQuery(countSql)) {
                assertTrue(rows.next());
                assertEquals(0, rows.getInt(1), "An empty database must not seed a production integration");
            }
        }
    }

    @Test
    @DisplayName("V18 updates source contracts to canonical topics")
    void migrate_v18_updatesSourceContractTopics() throws SQLException {
        // GIVEN
        String sql = "SELECT source_team, topic FROM reporting.source_contract "
                + "WHERE source_team IN ('T02', 'T03', 'T08')";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            Map<String, String> topics = new HashMap<>();
            while (resultSet.next()) {
                topics.put(resultSet.getString("source_team"), resultSet.getString("topic"));
            }
            assertEquals("courses.events", topics.get("T02"));
            assertEquals("challenges.events", topics.get("T03"));
            assertEquals("accounting.events", topics.get("T08"));
        }
    }

    @Test
    @DisplayName("V17 adds the nullable topic column to the outbox")
    void migrate_v17_addsNullableTopicColumnToOutbox() throws SQLException {
        // GIVEN
        String sql = "SELECT is_nullable FROM information_schema.columns WHERE table_schema = "
                + "'administration' AND table_name = 'outbox_message' AND column_name = 'topic'";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            assertTrue(resultSet.next(), "Missing column administration.outbox_message.topic");
            assertEquals("YES", resultSet.getString(1));
        }
    }

    @Test
    @DisplayName("The Backoffice schema holds no LLM tables: LLM governance belongs to T07")
    void migrate_allMigrations_createNoLlmTables() throws SQLException {
        // GIVEN
        String sql = "SELECT count(*) FROM information_schema.tables WHERE table_schema = "
                + "'administration' AND (table_name LIKE 'llm%' OR table_name LIKE 'golden%')";

        // WHEN / THEN
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            resultSet.next();
            assertEquals(0, resultSet.getInt(1));
        }
    }

    /**
     * Opens a JDBC connection to the migrated container.
     *
     * @return an open connection
     * @throws SQLException if the database is not reachable
     */
    private static Connection openConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    /**
     * Reads the consumers column of a parameter.
     *
     * @param paramKey   the parameter key
     * @param connection an open connection
     * @return the consumers value
     * @throws SQLException if the database is not reachable
     */
    private static String getConsumers(String paramKey, Connection connection) throws SQLException {
        String sql = "SELECT consumers FROM administration.global_parameter WHERE param_key = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, paramKey);
            try (ResultSet resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next(), "Missing parameter " + paramKey);
                return resultSet.getString(1);
            }
        }
    }
}
