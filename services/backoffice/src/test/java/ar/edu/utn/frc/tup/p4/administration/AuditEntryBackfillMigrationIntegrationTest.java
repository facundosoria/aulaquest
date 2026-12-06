package ar.edu.utn.frc.tup.p4.administration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLWarning;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Proves the V178 to V179 upgrade using real legacy organization rows. */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Organization audit history backfill on PostgreSQL")
class AuditEntryBackfillMigrationIntegrationTest {

    /** Schema immediately before the backfill. */
    private static final String BASE_VERSION = "178";

    /** Only the work unit migration is applied after seeding legacy data. */
    private static final String BACKFILL_VERSION = "179";

    /** Script executed directly to test actual SQL replay, not Flyway skipping. */
    private static final String BACKFILL_SCRIPT =
            "db/migration/V179__administration_audit_entry_backfill.sql";

    /** Primary organization of the legacy fixtures. */
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    /** Second organization proves that lag and labels cannot cross tenants. */
    private static final UUID OTHER_ORGANIZATION = UUID.fromString("22222222-2222-4222-8222-222222222222");

    /** Real database with the same PostgreSQL major version as local compose. */
    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    /** Recreates the actual V178 schema before each independent upgrade. */
    @BeforeEach
    void resetDatabase() {
        jdbc().execute("DROP SCHEMA IF EXISTS administration CASCADE");
        jdbc().execute("DROP SCHEMA IF EXISTS reporting CASCADE");
        flyway(BASE_VERSION).migrate();
    }

    /** Ensures global seed rows never fabricate organization history. */
    @Test
    @DisplayName("An empty organization database backfills nothing from global history")
    void migrate_noOrganizationRows_doesNotBackfillGlobalHistory() {
        // GIVEN
        assertTrue(jdbc().queryForObject(
                "SELECT count(*) > 0 FROM administration.global_parameter_history", Boolean.class));

        // WHEN
        flyway(BACKFILL_VERSION).migrate();

        // THEN
        assertEquals(0L, auditCount());
        assertTrue(flyway(BACKFILL_VERSION).validateWithResult().validationSuccessful);
    }

    /** Verifies version ordering independently of insertion and timestamp order. */
    @Test
    @DisplayName("History lag uses organization, key and version with UTC timestamps")
    void migrate_historyVersions_preservesMappingAndIsolatesLag() {
        // GIVEN
        UUID second = history(ORGANIZATION, "PAR-01", 2, "20", "Changed", "admin");
        UUID first = history(ORGANIZATION, "PAR-01", 1, "10", "SYSTEM_SEED", "SYSTEM_SEED");
        UUID otherTenant = history(OTHER_ORGANIZATION, "PAR-01", 1, "30", "Changed", "admin");
        UUID otherKey = history(ORGANIZATION, "org.missing", 2, "40", "Changed", "admin");
        jdbc().execute("UPDATE administration.organization_parameter_history "
                + "SET updated_at = TIMESTAMP '2026-10-02 12:34:56.123456' WHERE version = 1");

        // WHEN
        flyway(BACKFILL_VERSION).migrate();

        // THEN
        assertSnapshot(first, "PARAMETER_CHANGED", "GLOBAL_PARAMETER", null, "10");
        assertSnapshot(second, "PARAMETER_CHANGED", "GLOBAL_PARAMETER", "10", "20");
        assertSnapshot(otherTenant, "PARAMETER_CHANGED", "GLOBAL_PARAMETER", null, "30");
        assertSnapshot(otherKey, "PARAMETER_CHANGED", "GLOBAL_PARAMETER", null, "40");
        assertTrue(jdbc().queryForObject("""
                SELECT organization_id = ? AND entity_key = 'PAR-01'
                    AND occurred_at = TIMESTAMPTZ '2026-10-02 12:34:56.123456+00'
                    AND actor_id = 'SYSTEM_SEED' AND reason = 'SYSTEM_SEED'
                    AND source = 'backoffice-service'
                    AND source_event_id = 'organization_parameter_history:' || id
                    AND actor_name IS NULL AND actor_role IS NULL
                    AND correlation_id IS NULL AND course_id IS NULL
                FROM administration.audit_entry WHERE id = ?
                """, Boolean.class, ORGANIZATION, first));
    }

    /** Distinguishes override removal from organization definition deletion. */
    @Test
    @DisplayName("Deletion reasons select the right entity and before/after snapshots")
    void migrate_deletionReasons_preservesDeletedValueAndRemovalLag() {
        // GIVEN
        history(ORGANIZATION, "PAR-01", 1, "10", "Created", "admin");
        UUID removal = history(ORGANIZATION, "PAR-01", 2, "5", "OVERRIDE_REMOVED", "admin");
        history(ORGANIZATION, "org.deleted", 1, "10", "Created", "admin");
        UUID deletion = history(ORGANIZATION, "org.deleted", 2, "20",
                "ORGANIZATION_PARAMETER_DELETED", "admin");

        // WHEN
        flyway(BACKFILL_VERSION).migrate();

        // THEN
        assertSnapshot(removal, "PARAMETER_DELETED", "GLOBAL_PARAMETER", "10", "5");
        assertSnapshot(deletion, "PARAMETER_DELETED", "PARAMETER_DEFINITION", "20", null);
        assertEquals("ORGANIZATION_PARAMETER_DELETED", jdbc().queryForObject(
                "SELECT reason FROM administration.audit_entry WHERE id = ?", String.class, deletion));
    }

    /** Covers every actor classification for both legacy sources. */
    @Test
    @DisplayName("Null, blank and exact system actors are SYSTEM; other actors are PERSON")
    void migrate_legacyActors_classifiesBothSourcesWithoutChangingIds() {
        // GIVEN
        List<String> actors = Arrays.asList(null, "", " \t\n", "SYSTEM", "SYSTEM_SEED",
                "SYSTEM_JOB_01", "SYSTEM_", "SYSTEM_lower", "system", "admin");
        List<String> kinds = List.of("SYSTEM", "SYSTEM", "SYSTEM", "SYSTEM", "SYSTEM",
                "SYSTEM", "PERSON", "PERSON", "PERSON", "PERSON");
        List<UUID> historyIds = new ArrayList<>();
        List<UUID> definitionIds = new ArrayList<>();
        for (String actor : actors) {
            String key = "org.actor." + historyIds.size();
            historyIds.add(history(ORGANIZATION, key, 1, "1", "Changed", actor));
            definitionIds.add(actor == null ? null : definition(ORGANIZATION, key, "Actor", actor, "ACTIVE"));
        }

        // WHEN
        flyway(BACKFILL_VERSION).migrate();

        // THEN
        for (int index = 0; index < actors.size(); index++) {
            String actor = actors.get(index);
            assertActor(historyIds.get(index), actor, kinds.get(index));
            if (definitionIds.get(index) != null) {
                assertActor(definitionIds.get(index), actor, kinds.get(index));
            }
        }
    }

    /** Checks the full mapper field map, including nullable metadata. */
    @Test
    @DisplayName("Active and deprecated definitions retain creation identity, UTC time and all nine fields")
    void migrate_definitions_preservesCreationSnapshotForEveryStatus() {
        // GIVEN
        UUID active = definition(ORGANIZATION, "org.active", "Active", "admin", "ACTIVE");
        UUID deprecated = definition(ORGANIZATION, "org.deprecated", "Deprecated", "SYSTEM", "DEPRECATED");
        jdbc().execute("UPDATE administration.organization_parameter_definition "
                + "SET description = NULL, validation_rules = NULL WHERE status = 'DEPRECATED'");

        // WHEN
        flyway(BACKFILL_VERSION).migrate();

        // THEN
        for (UUID id : List.of(active, deprecated)) {
            assertTrue(jdbc().queryForObject("""
                    SELECT a.event_type = 'PARAMETER_DEFINITION_CREATED'
                        AND a.entity_type = 'PARAMETER_DEFINITION'
                        AND a.organization_id = d.organization_id AND a.entity_key = d.param_key
                        AND a.entity_label = d.name AND a.old_value IS NULL AND a.reason IS NULL
                        AND a.actor_id = d.created_by AND a.actor_name IS NULL AND a.actor_role IS NULL
                        AND a.correlation_id IS NULL AND a.source = 'backoffice-service'
                        AND a.source_event_id = 'organization_parameter_definition:' || d.id
                        AND a.occurred_at = TIMESTAMPTZ '2026-10-01 09:15:00+00'
                        AND a.new_value = jsonb_build_object(
                            'param_key', d.param_key, 'name', d.name, 'description', d.description,
                            'owner_microservice', d.owner_microservice, 'parameter_type', d.parameter_type,
                            'value_type', d.value_type, 'validation_rules', d.validation_rules,
                            'default_value', d.default_value, 'status', d.status)
                    FROM administration.audit_entry a
                    JOIN administration.organization_parameter_definition d ON d.id = a.id
                    WHERE a.id = ?
                    """, Boolean.class, id));
        }
    }

    /** Verifies labels use only metadata from the matching organization. */
    @Test
    @DisplayName("Organization names win over global names, then missing names fall back to keys")
    void migrate_currentLabels_usesTenantDefinitionThenCatalogThenKey() {
        // GIVEN
        jdbc().execute("UPDATE administration.global_parameter SET name = 'Global name' WHERE param_key = 'PAR-01'");
        definition(ORGANIZATION, "org.shared", "Tenant name", "admin", "DEPRECATED");
        jdbc().update("INSERT INTO administration.global_parameter (param_key, name, value) "
                + "VALUES ('org.shared', 'Catalog name', '1'::jsonb)");
        UUID local = history(ORGANIZATION, "org.shared", 1, "1", "Changed", "admin");
        UUID foreign = history(OTHER_ORGANIZATION, "org.shared", 1, "1", "Changed", "admin");
        UUID catalog = history(ORGANIZATION, "PAR-01", 1, "1", "Changed", "admin");
        UUID missing = history(OTHER_ORGANIZATION, "org.missing", 1, "1", "Changed", "admin");

        // WHEN
        flyway(BACKFILL_VERSION).migrate();

        // THEN
        assertLabel(local, "Tenant name");
        assertLabel(foreign, "Catalog name");
        assertLabel(catalog, "Global name");
        assertLabel(missing, "org.missing");
    }

    /** Replays the SQL and proves the partial source index, not just the UUID key. */
    @Test
    @DisplayName("SQL replay inserts nothing and existing source identities are not duplicated")
    void migrate_replayedScript_doesNotDuplicateEitherSource() throws SQLException, IOException {
        // GIVEN
        UUID historyId = history(ORGANIZATION, "org.replay", 1, "1", "Changed", "admin");
        definition(ORGANIZATION, "org.replay", "Replay", "admin", "ACTIVE");
        UUID existingId = UUID.randomUUID();
        jdbc().update("""
                INSERT INTO administration.audit_entry
                    (id, organization_id, occurred_at, event_type, entity_type, entity_key,
                     entity_label, actor_kind, source, source_event_id)
                VALUES (?, ?, CURRENT_TIMESTAMP, 'PARAMETER_CHANGED', 'GLOBAL_PARAMETER',
                    'org.replay', 'Existing', 'SYSTEM', 'backoffice-service', ?)
                """, existingId, ORGANIZATION, "organization_parameter_history:" + historyId);
        flyway(BACKFILL_VERSION).migrate();
        long before = auditCount();

        // WHEN
        replayScript();

        // THEN
        assertEquals(2L, before);
        assertEquals(before, auditCount());
        assertEquals(0L, jdbc().queryForObject(
                "SELECT count(*) FROM administration.audit_entry WHERE id = ?", Long.class, historyId));
        assertLabel(existingId, "Existing");
    }

    /** Historical sensitive values are masked during migration without emitting warnings. */
    @Test
    @DisplayName("Nested and scalar sensitive keys are masked during backfill without warnings")
    void migrate_sensitiveKeys_masksSnapshotsWithoutWarning() throws SQLException, IOException {
        // GIVEN
        String nestedValue = "{\"nested\":[{\"API_Key\":\"fixture-only\"}],\"max_tokens\":100}";
        String expectedNested = "{\"nested\":[{\"API_Key\":\"****\"}],\"max_tokens\":100}";
        UUID nestedId = history(ORGANIZATION, "org.sensitive", 1, nestedValue, "Changed", "admin");
        UUID scalarId = history(ORGANIZATION, "OPENAI_API_KEY", 1, "\"sk-fixture-secret\"", "Changed", "admin");
        flyway(BACKFILL_VERSION).migrate();

        // WHEN
        SQLWarning warning = replayScript();

        // THEN
        assertNull(warning);
        assertSnapshot(nestedId, "PARAMETER_CHANGED", "GLOBAL_PARAMETER", null, expectedNested);
        assertSnapshot(scalarId, "PARAMETER_CHANGED", "GLOBAL_PARAMETER", null, "\"****\"");
    }

    /** Pre-existing unmasked audit rows warn without printing stored secret values. */
    @Test
    @DisplayName("Pre-existing unmasked audit rows emit a value-free warning on replay")
    void replayScript_preExistingUnmaskedSnapshot_emitsValueFreeWarning() throws SQLException, IOException {
        // GIVEN
        flyway(BACKFILL_VERSION).migrate();
        UUID id = UUID.randomUUID();
        jdbc().update("""
                INSERT INTO administration.audit_entry (
                    id, organization_id, occurred_at, event_type, entity_type, entity_key, entity_label,
                    actor_id, actor_kind, new_value, source, source_event_id
                )
                VALUES (?, ?, TIMESTAMP '2026-10-01 09:15:00' AT TIME ZONE 'UTC',
                    'PARAMETER_CHANGED', 'GLOBAL_PARAMETER', 'org.sensitive', 'org.sensitive',
                    'admin', 'PERSON', '{"API_Key":"raw-legacy-secret"}'::jsonb,
                    'backoffice-service', ?)
                """, id, ORGANIZATION, "organization_parameter_history:" + id);

        // WHEN
        SQLWarning warning = replayScript();

        // THEN
        assertNotNull(warning);
        assertTrue(warning.getMessage().contains("sensitive"));
        assertFalse(warning.getMessage().contains("raw-legacy-secret"));
    }

    /** Empty history reasons normalize to NULL instead of persisting blank strings. */
    @Test
    @DisplayName("Empty legacy history reason normalizes to NULL during backfill")
    void migrate_emptyReason_normalizesToNull() {
        // GIVEN
        UUID id = history(ORGANIZATION, "org.empty_reason", 1, "10", "", "admin");

        // WHEN
        flyway(BACKFILL_VERSION).migrate();

        // THEN
        assertNull(jdbc().queryForObject(
                "SELECT reason FROM administration.audit_entry WHERE id = ?", String.class, id));
    }

    /** JSON null, scalars and the allowed max_tokens key are not secrets. */
    @Test
    @DisplayName("Allowed max_tokens and JSON null survive without sensitive-key warnings")
    void migrate_allowedKeysAndJsonNull_preservesValuesWithoutWarning() throws SQLException, IOException {
        // GIVEN
        UUID jsonNull = history(ORGANIZATION, "org.null", 1, "null", "Changed", "admin");
        String value = "{\"nested\":[{\"max_tokens\":100},null,true,\"token\"]}";
        UUID allowed = history(ORGANIZATION, "org.allowed", 1, value, "Changed", "admin");
        flyway(BACKFILL_VERSION).migrate();

        // WHEN
        SQLWarning warning = replayScript();

        // THEN
        assertNull(warning);
        assertSnapshot(jsonNull, "PARAMETER_CHANGED", "GLOBAL_PARAMETER", null, "null");
        assertSnapshot(allowed, "PARAMETER_CHANGED", "GLOBAL_PARAMETER", null, value);
    }

    /** Non-textual parameter values stay unmasked even when entity_key contains sensitive words. */
    @Test
    @DisplayName("Numeric and boolean values with sensitive entity_key survive backfill unmasked without warnings")
    void migrate_nonTextualValueWithSensitiveEntityKey_preservesValuesWithoutWarning() throws SQLException, IOException {
        // GIVEN
        UUID numericTokenCap = history(ORGANIZATION, "t07.chat.max_tokens_per_message", 1, "800", "Changed", "admin");
        UUID booleanAuthFlag = history(ORGANIZATION, "auth.requires_authorization", 1, "true", "Changed", "admin");
        UUID stringToken = history(ORGANIZATION, "t07.chat.service_token", 1, "\"tok-secret\"", "Changed", "admin");
        flyway(BACKFILL_VERSION).migrate();

        // WHEN
        SQLWarning warning = replayScript();

        // THEN
        assertNull(warning);
        assertSnapshot(numericTokenCap, "PARAMETER_CHANGED", "GLOBAL_PARAMETER", null, "800");
        assertSnapshot(booleanAuthFlag, "PARAMETER_CHANGED", "GLOBAL_PARAMETER", null, "true");
        assertSnapshot(stringToken, "PARAMETER_CHANGED", "GLOBAL_PARAMETER", null, "\"****\"");
    }

    /** Builds Flyway with a non-UTC session to detect implicit timestamp casts.
     * @param target final schema version
     * @return configured migration runner
     */
    private static Flyway flyway(String target) {
        return Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("administration", "reporting").defaultSchema("administration")
                .locations("classpath:db/migration").initSql("SET TIME ZONE 'America/Argentina/Buenos_Aires'")
                .target(target).load();
    }

    /** Opens JDBC access without starting the unrelated application context.
     * @return JDBC helper connected to the container
     */
    private static JdbcTemplate jdbc() {
        return new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
    }

    /** Inserts legacy history directly and returns its generated source id. */
    private static UUID history(UUID organization, String key, int version, String value, String reason, String actor) {
        return jdbc().queryForObject("""
                INSERT INTO administration.organization_parameter_history
                    (organization_id, param_key, version, value, reason, updated_by, updated_at)
                VALUES (?, ?, ?, ?::jsonb, ?, ?, TIMESTAMP '2026-10-01 09:15:00') RETURNING id
                """, UUID.class, organization, key, version, value, reason, actor);
    }

    /** Inserts all legacy mapper fields and returns the definition source id. */
    private static UUID definition(UUID organization, String key, String name, String actor, String status) {
        return jdbc().queryForObject("""
                INSERT INTO administration.organization_parameter_definition
                    (organization_id, param_key, name, description, owner_microservice, parameter_type,
                     value_type, validation_rules, default_value, status, origin, created_at, created_by)
                VALUES (?, ?, ?, 'Description', 'T12', 'COURSE', 'INTEGER', '{"min":0}'::jsonb,
                    '10'::jsonb, ?, 'MANUAL', TIMESTAMP '2026-10-01 09:15:00', ?) RETURNING id
                """, UUID.class, organization, key, name, status, actor);
    }

    /** Compares JSON structurally, keeping SQL NULL distinct from JSON null. */
    private static void assertSnapshot(UUID id, String event, String entity, String oldValue, String newValue) {
        assertTrue(jdbc().queryForObject("""
                SELECT event_type = ? AND entity_type = ?
                    AND old_value IS NOT DISTINCT FROM ?::jsonb
                    AND new_value IS NOT DISTINCT FROM ?::jsonb
                FROM administration.audit_entry WHERE id = ?
                """, Boolean.class, event, entity, oldValue, newValue, id));
    }

    /** Asserts actor identity independently of the classification policy.
     * @param id source id
     * @param actor unchanged legacy actor
     * @param kind expected actor kind
     */
    private static void assertActor(UUID id, String actor, String kind) {
        assertEquals(actor, jdbc().queryForObject(
                "SELECT actor_id FROM administration.audit_entry WHERE id = ?", String.class, id));
        assertEquals(kind, jdbc().queryForObject(
                "SELECT actor_kind FROM administration.audit_entry WHERE id = ?", String.class, id));
    }

    /** Asserts the migration-time label.
     * @param id source id
     * @param label expected label
     */
    private static void assertLabel(UUID id, String label) {
        assertEquals(label, jdbc().queryForObject(
                "SELECT entity_label FROM administration.audit_entry WHERE id = ?", String.class, id));
    }

    /** Counts all audit rows, including any unexpected global history.
     * @return total audit rows
     */
    private static long auditCount() {
        return jdbc().queryForObject("SELECT count(*) FROM administration.audit_entry", Long.class);
    }

    /** Executes the real script again, bypassing Flyway's applied-version guard.
     * @return database warning, if sensitive keys were found
     * @throws SQLException if script replay fails
     * @throws IOException if the migration resource cannot be read
     */
    private static SQLWarning replayScript() throws SQLException, IOException {
        String sql = new ClassPathResource(BACKFILL_SCRIPT).getContentAsString(StandardCharsets.UTF_8);
        try (Connection connection = jdbc().getDataSource().getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
            return statement.getWarnings();
        }
    }
}
