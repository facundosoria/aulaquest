package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.AuditEntry;
import ar.edu.utn.frc.tup.p4.administration.repositories.AuditEntryRepository;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSnapshotSanitizer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises V178 and the real recorder on an isolated PostgreSQL database. */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = AuditRecorderIntegrationTest.AuditConfiguration.class)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@DisplayName("Audit recorder foundation on PostgreSQL")
class AuditRecorderIntegrationTest {

    /** Isolated cluster without V20's backoffice_rls role. */
    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withInitScript("db/audit-entry-foundation-init.sql");

    /** Fixed tenant for assertions. */
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();

    /** Non-default source used to test partial uniqueness. */
    private static final String SOURCE = "courses";

    /** Service behind Spring's transaction proxy. */
    private final AuditRecorder recorder;

    /** Real repository and JSONB mapping. */
    private final AuditEntryRepository repository;

    /** Direct SQL for constraints, triggers and cleanup. */
    private final JdbcTemplate jdbc;

    /** Caller-owned business transaction. */
    private final TransactionTemplate transaction;

    /** Injects the real persistence boundary and caller transaction manager.
     * @param recorder proxied audit recorder
     * @param repository audit persistence
     * @param jdbc direct database access
     * @param transactionManager caller transaction manager
     */
    AuditRecorderIntegrationTest(AuditRecorder recorder, AuditEntryRepository repository,
                                JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.recorder = recorder;
        this.repository = repository;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** Registers focused V178 migration and persistence settings.
     * @param registry test property registry
     */
    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "none");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.schemas", () -> "administration");
        registry.add("spring.flyway.default-schema", () -> "administration");
        registry.add("spring.flyway.baseline-on-migrate", () -> "true");
        registry.add("spring.flyway.baseline-version", () -> "177");
        registry.add("spring.flyway.target", () -> "178");
    }

    /** Truncates entries with trigger disabled only for test cleanup. */
    @AfterEach
    void cleanAuditEntries() {
        jdbc.execute("ALTER TABLE administration.audit_entry DISABLE TRIGGER trg_audit_entry_append_only_truncate");
        try {
            jdbc.execute("TRUNCATE TABLE administration.audit_entry");
        } finally {
            jdbc.execute("ALTER TABLE administration.audit_entry ENABLE TRIGGER trg_audit_entry_append_only_truncate");
        }
    }

    /** Supplies a local administrative action.
     * @return a required-fields-only action
     */
    private static AuditRecord.AuditRecordBuilder action() {
        return AuditRecord.builder().organizationId(ORGANIZATION_ID).eventType("PARAMETER_CHANGED")
                .entityType("PARAMETER").entityKey("PAR-01").actorKind(AuditActorKind.PERSON);
    }

    /** Verifies record callerCommits persistsInSameTransaction. */
    @Test
    @DisplayName("A committed row is visible inside the caller transaction and afterward")
    void record_callerCommits_persistsInSameTransaction() {
        // GIVEN
        AuditRecord record = action().build();
        // WHEN
        transaction.executeWithoutResult(status -> {
            recorder.record(record);
            repository.flush();
            assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM administration.audit_entry", Long.class));
        });
        // THEN
        List<AuditEntry> entries = repository.findAll();
        assertEquals(1, entries.size());
        assertNotNull(entries.getFirst().getId());
        assertEquals(ORGANIZATION_ID, entries.getFirst().getOrganizationId());
    }

    /** Verifies record callerFails leavesNoRow. */
    @Test
    @DisplayName("An exception after the audit write rolls back the same transaction")
    void record_callerFails_leavesNoRow() {
        // GIVEN
        AuditRecord record = action().build();
        // WHEN
        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            recorder.record(record);
            repository.flush();
            throw new IllegalStateException("Business action failed");
        }));
        // THEN
        assertEquals(0L, repository.count());
    }

    /** Verifies record noCallerTransaction throwsIllegalStateException. */
    @Test
    @DisplayName("The proxied service rejects calls without a caller transaction")
    void record_noCallerTransaction_throwsIllegalStateException() {
        // GIVEN
        AuditRecord record = action().build();
        // WHEN / THEN
        assertThrows(IllegalStateException.class, () -> recorder.record(record));
        assertEquals(0L, repository.count());
    }

    /** Verifies record readOnlyCaller throwsIllegalStateException. */
    @Test
    @DisplayName("A read-only caller transaction cannot record an entry")
    void record_readOnlyCaller_throwsIllegalStateException() {
        // GIVEN
        TransactionTemplate readOnly = new TransactionTemplate(transaction.getTransactionManager());
        readOnly.setReadOnly(true);
        AuditRecord record = action().build();
        // WHEN / THEN
        assertThrows(IllegalStateException.class,
                () -> readOnly.executeWithoutResult(status -> recorder.record(record)));
        assertEquals(0L, repository.count());
    }

    /** Verifies migration updateOrDelete rejectsMutation.
     * @param sql scenario input
     */
    @ParameterizedTest
    @ValueSource(strings = {"UPDATE administration.audit_entry SET entity_label = 'changed'",
            "DELETE FROM administration.audit_entry",
            "TRUNCATE TABLE administration.audit_entry"})
    @DisplayName("Append-only enforcement rejects SQL UPDATE, DELETE and TRUNCATE")
    void migration_updateOrDelete_rejectsMutation(String sql) {
        // GIVEN
        transaction.executeWithoutResult(status -> recorder.record(action().build()));
        // WHEN
        DataAccessException error = assertThrows(DataAccessException.class, () -> jdbc.execute(sql));
        // THEN
        assertTrue(error.getMostSpecificCause().getMessage().contains("administration.audit_entry is append-only"));
        assertEquals(1L, repository.count());
    }

    /** Verifies record snapshots roundTripAsJsonb. */
    @Test
    @DisplayName("JSONB snapshots round-trip through the converter after masking")
    void record_snapshots_roundTripAsJsonb() {
        // GIVEN
        Instant occurredAt = Instant.parse("2026-01-01T12:00:00Z");
        AuditRecord record = action().occurredAt(occurredAt)
                .oldValue(Map.of("api_key", "hidden", "enabled", true))
                .newValue(List.of(Map.of("nested", Map.of("Token", "hidden"), "max_tokens", 4096)))
                .build();
        // WHEN
        transaction.executeWithoutResult(status -> recorder.record(record));
        // THEN
        AuditEntry entry = repository.findAll().getFirst();
        assertEquals(occurredAt, entry.getOccurredAt());
        assertEquals(Map.of("api_key", "****", "enabled", true), entry.getOldValue());
        assertEquals(List.of(Map.of("nested", Map.of("Token", "****"), "max_tokens", 4096)), entry.getNewValue());
        assertEquals("object", jdbc.queryForObject(
                "SELECT jsonb_typeof(old_value) FROM administration.audit_entry", String.class));
        assertEquals("array", jdbc.queryForObject(
                "SELECT jsonb_typeof(new_value) FROM administration.audit_entry", String.class));
    }

    /** Verifies record duplicateSourceEvent rejectsOnlyNonNullDuplicate. */
    @Test
    @DisplayName("Source event uniqueness is partial and scoped to its source")
    void record_duplicateSourceEvent_rejectsOnlyNonNullDuplicate() {
        // GIVEN
        transaction.executeWithoutResult(status -> recorder.record(action().source(SOURCE).sourceEventId("evt-1").build()));
        // WHEN / THEN
        assertTrue(repository.existsBySourceAndSourceEventId(SOURCE, "evt-1"));
        assertFalse(repository.existsBySourceAndSourceEventId(SOURCE, "other"));
        assertThrows(DataIntegrityViolationException.class, () -> transaction.executeWithoutResult(status -> {
            recorder.record(action().source(SOURCE).sourceEventId("evt-1").build());
            repository.flush();
        }));
        transaction.executeWithoutResult(status -> {
            recorder.record(action().source("another-service").sourceEventId("evt-1").build());
            recorder.record(action().source(SOURCE).build());
            recorder.record(action().source(SOURCE).build());
        });
        assertEquals(4L, repository.count());
    }

    /** Verifies migration unknownActorKind rejectsInsert. */
    @Test
    @DisplayName("The database independently validates actor kinds")
    void migration_unknownActorKind_rejectsInsert() {
        // GIVEN
        transaction.executeWithoutResult(status -> recorder.record(action().build()));
        // WHEN / THEN
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.execute(
                "INSERT INTO administration.audit_entry "
                        + "(organization_id, occurred_at, event_type, entity_type, entity_key, entity_label, actor_kind, source) "
                        + "SELECT organization_id, occurred_at, event_type, entity_type, entity_key, entity_label, "
                        + "'UNKNOWN', source FROM administration.audit_entry"));
        assertEquals(1L, repository.count());
    }

    /** Verifies migration missingRlsRole succeedsWithoutPolicies. */
    @Test
    @DisplayName("V178 runs without an RLS role and does not enable RLS")
    void migration_missingRlsRole_succeedsWithoutPolicies() {
        // GIVEN / WHEN
        Boolean rls = jdbc.queryForObject(
                "SELECT relrowsecurity FROM pg_class WHERE oid = 'administration.audit_entry'::regclass", Boolean.class);
        // THEN
        assertEquals(Boolean.FALSE, rls);
        assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM pg_roles WHERE rolname = 'backoffice_rls'", Long.class));
        assertEquals(1L, jdbc.queryForObject(
                "SELECT count(*) FROM administration.flyway_schema_history WHERE version = '178' AND success", Long.class));
    }

    /** Verifies migration existingRole grantsSelectOnly. */
    @Test
    @DisplayName("V178 grants read-only access when the RLS role already exists")
    void migration_existingRole_grantsSelectOnly() {
        // GIVEN
        jdbc.execute("CREATE ROLE backoffice_rls NOLOGIN");
        jdbc.execute("CREATE DATABASE audit_grant_test");
        JdbcTemplate isolated = isolatedDatabase("audit_grant_test");
        try {
            // WHEN
            migrateFoundation(isolated, "audit_grant_test", POSTGRES.getUsername(), POSTGRES.getPassword());
            // THEN
            assertEquals(Boolean.TRUE, isolated.queryForObject(
                    "SELECT has_table_privilege('backoffice_rls', 'administration.audit_entry', 'SELECT')", Boolean.class));
            assertEquals(Boolean.FALSE, isolated.queryForObject(
                    "SELECT has_table_privilege('backoffice_rls', 'administration.audit_entry', 'UPDATE')", Boolean.class));
        } finally {
            jdbc.execute("DROP DATABASE audit_grant_test WITH (FORCE)");
            jdbc.execute("DROP ROLE backoffice_rls");
        }
    }

    /** Verifies migration extensionForbidden skipsOnlyTrigramIndexes. */
    @Test
    @DisplayName("Lack of extension privileges does not prevent the audit migration")
    void migration_extensionForbidden_skipsOnlyTrigramIndexes() {
        // GIVEN
        jdbc.execute("CREATE ROLE audit_migrator LOGIN PASSWORD 'audit-test-only'");
        jdbc.execute("CREATE DATABASE audit_extension_test");
        JdbcTemplate isolated = isolatedDatabase("audit_extension_test");
        try {
            isolated.execute("CREATE SCHEMA administration AUTHORIZATION audit_migrator");
            isolated.execute("CREATE TABLE administration.audit_test_baseline (id INTEGER)");
            isolated.execute("ALTER TABLE administration.audit_test_baseline OWNER TO audit_migrator");
            // WHEN
            Flyway.configure().dataSource(databaseUrl("audit_extension_test"), "audit_migrator", "audit-test-only")
                    .schemas("administration").defaultSchema("administration").baselineOnMigrate(true)
                    .baselineVersion("177").target("178").load().migrate();
            // THEN
            assertNotNull(isolated.queryForObject("SELECT to_regclass('administration.audit_entry')::text", String.class));
            assertEquals(0L, isolated.queryForObject(
                    "SELECT count(*) FROM pg_extension WHERE extname = 'pg_trgm'", Long.class));
            assertEquals(0L, isolated.queryForObject(
                    "SELECT count(*) FROM pg_indexes WHERE indexname LIKE 'idx_audit_entry_search_%'", Long.class));
        } finally {
            jdbc.execute("DROP DATABASE audit_extension_test WITH (FORCE)");
            jdbc.execute("DROP ROLE audit_migrator");
        }
    }

    /** Verifies all four trigram search indexes exist on a superuser-migrated schema. */
    @Test
    @DisplayName("Flyway V178 creates all four GIN trigram search indexes")
    void migration_defaultSuperuser_createsFourSearchGinIndexes() {
        // GIVEN
        String sql = "SELECT indexname FROM pg_indexes WHERE schemaname = 'administration' "
                + "AND tablename = 'audit_entry' AND indexname LIKE 'idx_audit_entry_search_%' "
                + "AND indexdef LIKE '%USING gin%' ORDER BY indexname";

        // WHEN
        List<String> indexes = jdbc.queryForList(sql, String.class);

        // THEN
        assertEquals(List.of(
                "idx_audit_entry_search_actor",
                "idx_audit_entry_search_key",
                "idx_audit_entry_search_label",
                "idx_audit_entry_search_reason"), indexes);
    }

    /** Creates a datasource for an isolated migration database.
     * @param database database name
     * @return direct JDBC access without a connection pool
     */
    private JdbcTemplate isolatedDatabase(String database) {
        return new JdbcTemplate(new DriverManagerDataSource(databaseUrl(database),
                POSTGRES.getUsername(), POSTGRES.getPassword()));
    }

    /** Resolves an isolated database in the same test cluster.
     * @param database database name
     * @return JDBC connection URL
     */
    private static String databaseUrl(String database) {
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + database;
    }

    /** Runs the production V178 resource without unrelated migrations.
     * @param isolated isolated database access
     * @param database database name
     * @param username migration principal
     * @param password migration password
     */
    private void migrateFoundation(JdbcTemplate isolated, String database, String username, String password) {
        isolated.execute("CREATE SCHEMA administration");
        isolated.execute("CREATE TABLE administration.audit_test_baseline (id INTEGER)");
        Flyway.configure().dataSource(databaseUrl(database), username, password)
                .schemas("administration").defaultSchema("administration")
                .baselineOnMigrate(true).baselineVersion("177").target("178").load().migrate();
    }

    /** Starts only the real audit and persistence components. */
    @Configuration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = AuditEntry.class)
    @EnableJpaRepositories(basePackageClasses = AuditEntryRepository.class)
    @Import({AuditRecorderImpl.class, AuditSnapshotSanitizer.class, AuditCorrelationResolver.class,
            AuditActorContext.class})
    static class AuditConfiguration {
    }
}
