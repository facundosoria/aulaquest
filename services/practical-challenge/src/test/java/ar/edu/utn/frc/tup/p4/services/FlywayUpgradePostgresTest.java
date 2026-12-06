package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Production order and explicit reconciliation of historical V55/V56 variants on disposable PostgreSQL. */
@Testcontainers
class FlywayUpgradePostgresTest {
    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(FlywayUpgradePostgresTest.class);

    /** Last version whose tables accept rows without an organization: historical data upgrades stop here. */
    private static final String HISTORICAL_TARGET = "108";

    /** Organization used by schema fixtures; never a real tenant. */
    private static final String TEST_ORGANIZATION = "7e570000-0000-4000-8000-000000000001";

    @TempDir
    private Path historicalScripts;

    private JdbcTemplate database(String schema) {
        DriverManagerDataSource source = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl() + "&currentSchema=" + schema, POSTGRES.getUsername(), POSTGRES.getPassword());
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE SCHEMA " + schema);
        return jdbc;
    }

    /** The highest V migration under db/migration, so a new migration does not have to edit these tests. */
    private static final String LATEST_MIGRATION_VERSION = latestMigrationVersion();

    private static String latestMigrationVersion() {
        try {
            org.springframework.core.io.Resource[] scripts =
                    new org.springframework.core.io.support.PathMatchingResourcePatternResolver()
                            .getResources("classpath:db/migration/V*__*.sql");
            return java.util.Arrays.stream(scripts)
                    .map(script -> script.getFilename().substring(1, script.getFilename().indexOf("__")))
                    .max(java.util.Comparator.comparing(org.flywaydb.core.api.MigrationVersion::fromVersion))
                    .orElseThrow();
        } catch (java.io.IOException unreadable) {
            throw new IllegalStateException("The migrations cannot be listed", unreadable);
        }
    }

    private Flyway flyway(JdbcTemplate jdbc, String schema, String target) {
        return Flyway.configure().dataSource(jdbc.getDataSource()).schemas(schema)
                .locations("classpath:db/migration").outOfOrder(false).target(target).load();
    }

    @Test
    void aFreshDatabaseMigratesAndValidatesThroughTheLatestVersion() {
        JdbcTemplate jdbc = database("fresh_latest");
        Flyway migration = flyway(jdbc, "fresh_latest", "latest");

        assertThat(migration.migrate().migrationsExecuted).isPositive();
        migration.validate();

        assertThat(migration.info().current().getVersion().getVersion()).isEqualTo(LATEST_MIGRATION_VERSION);
        assertThat(jdbc.queryForObject("SELECT to_regclass('llm_grading_prompt_approvals') IS NOT NULL", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns "
                + "WHERE table_schema = 'fresh_latest' AND table_name = 'practical_challenges' "
                + "AND column_name = 'creation_request_hash'", String.class)).isEqualTo("YES");
        assertThat(jdbc.queryForObject("SELECT count(queued_at) FROM engine_corrections", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT column_default FROM information_schema.columns "
                + "WHERE table_schema = 'fresh_latest' AND table_name = 'challenge_types' "
                + "AND column_name = 'frontend_kind'", String.class)).contains("NONE");

        assertThat(migration.info().pending()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_schema = 'fresh_latest' AND ((table_name = 'attempts' "
                + "AND column_name = 'course_section_id') OR (table_name = 'tutor_interactions' "
                + "AND column_name = 'document_selection_hash'))", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_schema = 'fresh_latest' AND table_name = 'inline_grading_versions' "
                + "AND column_name = 'tests_commit_sha'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.key_column_usage "
                + "WHERE table_schema = 'fresh_latest' AND constraint_name = 'uq_inline_grading_version'",
                Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE schemaname = 'fresh_latest' "
                + "AND indexname = 'uq_inline_grading_version_legacy'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evaluation_profiles "
                + "WHERE name IN ('javascript-correctness', 'typescript-correctness', 'sql-correctness')", Integer.class))
                .isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT to_regclass('attempt_review_marks') IS NOT NULL", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('bug_fix_baselines') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('authoring_operations') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('authoring_proposals') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('teacher_git_authorization') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('teacher_git_credential_group') IS NOT NULL",
                Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('teacher_git_credential_activity') IS NOT NULL",
                Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'teacher_git_authorization' AND column_name = 'expires_at'",
                String.class)).isEqualTo("YES");
        assertThat(jdbc.queryForObject("SELECT to_regclass('challenge_template_version') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'refactoring_previews' AND column_name IN "
                + "('template_commit_sha', 'dispatch_started_at', 'recovery_requested_at')", Integer.class))
                .isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE schemaname = current_schema() "
                + "AND indexname = 'ux_refactoring_baseline_pending'", Integer.class)).isEqualTo(1);
        assertThat(migration.migrate().migrationsExecuted).isZero();
    }

    @Test
    void anExistingDevelopV167DatabaseUpgradesWithAttemptProvisioning() {
        JdbcTemplate jdbc = database("upgrade_develop_v167");
        Flyway baseline = flyway(jdbc, "upgrade_develop_v167", "167");
        baseline.migrate();
        baseline.validate();

        Flyway upgrade = flyway(jdbc, "upgrade_develop_v167", "latest");
        // V168-V170 come from the asynchronous attempt provisioning, V171 from the components layout,
        // V173 from the engine correction queue clock index, V174 from the desktop readiness signal, V175-V177 from
        // develop, V178 from the composition migration source, V179 from the student evidence of the
        // grading plan items, V180 from the challenge stack layers, V181 from the template commit of a bug-fix
        // preview, V182 from the retest origin of a grade revision, and V183-V190 from the AI policy, evidence and
        // assistant tables. Every pending migration runs once, so a new one does not need this count to be edited.
        int pending = upgrade.info().pending().length;
        assertThat(pending).isGreaterThanOrEqualTo(21);
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(pending);
        upgrade.validate();
        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo(LATEST_MIGRATION_VERSION);
        assertThat(jdbc.queryForObject("SELECT to_regclass('attempt_abort_fences') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT character_maximum_length FROM information_schema.columns "
                + "WHERE table_schema = 'upgrade_develop_v167' AND table_name = 'attempts' "
                + "AND column_name = 'repository_provider_id'", Integer.class)).isEqualTo(255);
        assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns "
                + "WHERE table_schema = 'upgrade_develop_v167' AND table_name = 'practical_challenges' "
                + "AND column_name = 'components_layout'", String.class)).isEqualTo("NO");
    }

    @Test
    void anExistingV81DatabaseUpgradesWithTeacherCredentialsAndImmutableTemplateVersions() {
        JdbcTemplate jdbc = database("upgrade_v81_teacher_git");
        Flyway baseline = flyway(jdbc, "upgrade_v81_teacher_git", "81");
        assertThat(baseline.migrate().migrationsExecuted).isPositive();
        baseline.validate();
        assertThat(jdbc.queryForObject("SELECT to_regclass('teacher_git_authorization') IS NOT NULL", Boolean.class))
                .isFalse();

        Flyway upgrade = flyway(jdbc, "upgrade_v81_teacher_git", "latest");
        int pending = upgrade.info().pending().length;
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(pending);
        upgrade.validate();

        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo(LATEST_MIGRATION_VERSION);
        assertThat(jdbc.queryForObject("SELECT to_regclass('teacher_git_authorization') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns "
                + "WHERE table_schema = 'upgrade_v81_teacher_git' AND table_name = 'practical_challenges' "
                + "AND column_name = 'creation_request_hash'", String.class)).isEqualTo("YES");
        assertThat(jdbc.queryForObject("SELECT to_regclass('teacher_git_credential_group') IS NOT NULL",
                Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('teacher_git_credential_activity') IS NOT NULL",
                Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'teacher_git_authorization' AND column_name = 'expires_at'",
                String.class)).isEqualTo("YES");
        assertThat(jdbc.queryForObject("SELECT to_regclass('challenge_template_version') IS NOT NULL", Boolean.class))
                .isTrue();
    }

    @Test
    void theOriginalBaselineUpgradesToTheRenumberedAuthoringMigration() {
        JdbcTemplate jdbc = database("upgrade_authoring_v75");
        flyway(jdbc, "upgrade_authoring_v75", "62").migrate();
        assertThat(jdbc.queryForObject("SELECT to_regclass('authoring_operations') IS NOT NULL", Boolean.class))
                .isFalse();

        Flyway upgrade = flyway(jdbc, "upgrade_authoring_v75", "75");
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(13);
        upgrade.validate();

        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("75");
        assertThat(jdbc.queryForObject("SELECT to_regclass('authoring_operations') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('authoring_proposals') IS NOT NULL", Boolean.class))
                .isTrue();
    }

    @Test
    void anExistingV80UpgradeAddsANullableGradingModeAndKeepsTheAttempts() {
        JdbcTemplate jdbc = database("upgrade_v80_grading_mode");
        Flyway baseline = flyway(jdbc, "upgrade_v80_grading_mode", "80");
        assertThat(baseline.migrate().migrationsExecuted).isPositive();
        baseline.validate();
        assertThat(gradingModeColumns(jdbc, "attempts")).isZero();

        Flyway upgrade = flyway(jdbc, "upgrade_v80_grading_mode", "latest");
        int pending = upgrade.info().pending().length;
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(pending);
        upgrade.validate();

        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo(LATEST_MIGRATION_VERSION);
        assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'attempts' AND column_name = 'grading_mode'", String.class))
                .isEqualTo("YES");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempts WHERE grading_mode IS NOT NULL", Integer.class))
                .isZero();
    }

    @Test
    void anExistingV85UpgradeDropsTheHeldAdjustmentsAndTheDeliveryStatusAndKeepsTheRestImmutable() {
        JdbcTemplate jdbc = database("upgrade_v85_delivery_status");
        Flyway baseline = flyway(jdbc, "upgrade_v85_delivery_status", "85");
        assertThat(baseline.migrate().migrationsExecuted).isPositive();
        baseline.validate();
        insertAdjustment(jdbc, "v85-held", "HELD");
        insertAdjustment(jdbc, "v85-pending", "PENDING");

        Flyway upgrade = flyway(jdbc, "upgrade_v85_delivery_status", "latest");
        // The pending migration set is determined dynamically.
        int pending = upgrade.info().pending().length;
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(pending);
        upgrade.validate();

        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo(LATEST_MIGRATION_VERSION);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'attempt_template_bindings' AND column_name = 'type_rule_version'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(type_rule_version) FROM attempt_template_bindings", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'engine_corrections' AND column_name = 'type_gate_met'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(type_gate_met) FROM engine_corrections", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'attempt_regrade_plan_evidence' AND column_name = 'type_gate_met'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(type_gate_met) FROM attempt_regrade_plan_evidence", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM llm_grading_prompt_approvals", Integer.class)).isZero();
        assertThat(jdbc.queryForList("SELECT attempt_id FROM attempt_grade_adjustments", String.class))
                .containsExactly("v85-pending");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'attempt_grade_adjustments' AND column_name = 'delivery_status'",
                Integer.class)).isZero();
        assertThatThrownBy(() -> jdbc.update("UPDATE attempt_grade_adjustments SET reason = 'changed'"))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM attempt_grade_adjustments"))
                .isInstanceOf(DataAccessException.class);
    }

    private static void insertAdjustment(JdbcTemplate jdbc, String attempt, String deliveryStatus) {
        jdbc.update("INSERT INTO attempt_grade_adjustments (id, attempt_id, grade_revision, previous_quality, quality, "
                + "reason, performed_by, confirmed_at, correction_id, delivery_status) "
                + "VALUES (gen_random_uuid(), ?, 2, 70.00, 80.00, 'reason', 'teacher', now(), gen_random_uuid(), ?)",
                attempt, deliveryStatus);
    }

    private static Integer gradingModeColumns(JdbcTemplate jdbc, String table) {
        return jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = ? AND column_name = 'grading_mode'", Integer.class, table);
    }

    @Test
    void anExistingV83UpgradeAddsTheOutboxRetryColumnsAndKeepsTheStoredEvents() {
        JdbcTemplate jdbc = database("upgrade_v83_outbox_backoff");
        Flyway baseline = flyway(jdbc, "upgrade_v83_outbox_backoff", "83");
        assertThat(baseline.migrate().migrationsExecuted).isPositive();
        baseline.validate();
        String attempt = attempt(jdbc, challenge(jdbc));
        jdbc.update("INSERT INTO platform_event_outbox (message_key, topic, event_body, created_at) "
                + "VALUES (?, 'challenges.events', ?, now())", attempt,
                "{\"event_type\":\"ATTEMPT_FINALIZED\",\"payload\":{\"attempt_id\":\"" + attempt + "\"}}");

        Flyway upgrade = flyway(jdbc, "upgrade_v83_outbox_backoff", HISTORICAL_TARGET);
        int pending = upgrade.info().pending().length;
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(pending);
        upgrade.validate();

        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo(HISTORICAL_TARGET);
        assertThat(jdbc.queryForObject("SELECT attempts FROM platform_event_outbox WHERE message_key = ?",
                Integer.class, attempt)).isZero();
        assertThat(jdbc.queryForObject("SELECT next_attempt_at FROM platform_event_outbox "
                + "WHERE message_key = ?", java.sql.Timestamp.class, attempt)).isNull();
    }

    @Test
    void aDatabaseAlreadyAtV229UpgradesWithTheCopiesTableAndRequiresItsOrganization() {
        String schema = "existing_v229_to_copies";
        JdbcTemplate jdbc = database(schema);
        flyway(jdbc, schema, "229").migrate();

        Flyway upgrade = flyway(jdbc, schema, LATEST_MIGRATION_VERSION);
        // V230 creates the copies table and V231 adds the owner token of an attempt to it.
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(2);
        upgrade.validate();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'practical_challenge_copies' AND column_name = 'claim_token'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'practical_challenge_copies' AND column_name = 'organization_id'",
                String.class)).isEqualTo("NO");
        assertThat(jdbc.queryForObject("SELECT column_default FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'practical_challenge_copies' AND column_name = 'organization_id'",
                String.class)).isNull();
    }

    @Test
    void v109AppliesCleanlyToAnEmptyV108SchemaAndLeavesNoOrganizationDefault() {
        String schema = "empty_v108_to_v109";
        JdbcTemplate jdbc = database(schema);
        flyway(jdbc, schema, HISTORICAL_TARGET).migrate();

        Flyway upgrade = flyway(jdbc, schema, "109");
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(1);
        upgrade.validate();

        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("109");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND column_name = 'organization_id' AND column_default IS NOT NULL",
                Integer.class)).isZero();
        assertThat(jdbc.queryForList("SELECT table_name FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND column_name = 'organization_id' AND is_nullable = 'NO' ORDER BY 1",
                String.class)).containsExactly("attempts", "git_evidence_outbox", "llm_event_outbox",
                "motor_ai_outbox", "practical_challenges");
        assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'platform_event_outbox' AND column_name = 'organization_id'",
                String.class)).isEqualTo("YES");
        assertThat(upgrade.migrate().migrationsExecuted).isZero();
    }

    @Test
    void v109RejectsAnInsertWithoutOrganizationInEveryScopedTable() {
        String schema = "v109_requires_organization";
        JdbcTemplate jdbc = database(schema);
        flyway(jdbc, schema, "latest").migrate();
        String challenge = challenge(jdbc);
        String attempt = attempt(jdbc, challenge);
        UUID session = UUID.randomUUID();
        jdbc.update("INSERT INTO assessment_sessions (session_id,attempt_id,student_id,state,liveness,device_key_id,"
                + "device_public_key,install_id,app_version,os,token_expires_at,scopes,created_at,version) "
                + "VALUES (?,?,'student','ENDED','OFFLINE','key','public-key',?,'1','test',now(),'GIT',now(),0)",
                session, attempt, UUID.randomUUID());

        assertThatThrownBy(() -> jdbc.update("INSERT INTO practical_challenges (practical_challenge_id,"
                + "challenge_type_id,statement,repository_url,version_commit_sha,creation_datetime,version) "
                + "SELECT ?, challenge_type_id, 'test', 'https://example.invalid', 'sha', now(), 1 "
                + "FROM practical_challenges LIMIT 1", UUID.randomUUID().toString()))
                .hasStackTraceContaining("organization_id");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, "
                + "repository_url, creation_datetime) VALUES (?, ?, 'https://example.invalid/attempt', now())",
                UUID.randomUUID().toString(), challenge)).hasStackTraceContaining("organization_id");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO llm_event_outbox (event_id,aggregate_id,event_type,"
                + "event_body,traceparent,request_id,status,attempts,created_at,next_attempt_at) "
                + "VALUES (?,?,'ATTEMPT_CLOSED','{}','trace','request','PENDING',0,now(),now())",
                UUID.randomUUID(), attempt)).hasStackTraceContaining("organization_id");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO motor_ai_outbox (id,attempt_id,identity_key,kind,body,"
                + "traceparent,request_id,status,created_at,next_attempt_at,attempts) "
                + "VALUES (?,?,?,'ANNOUNCEMENT','{}','trace','request','PENDING',now(),now(),0)",
                UUID.randomUUID(), attempt, UUID.randomUUID().toString())).hasStackTraceContaining("organization_id");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO git_evidence_outbox (evidence_id,session_id,attempt_id,"
                + "request_id,accepted_at,payload,delivery_state,attempts) "
                + "VALUES (?,?,?,?,now(),'{}'::jsonb,'PENDING',0)",
                UUID.randomUUID(), session, attempt, UUID.randomUUID())).hasStackTraceContaining("organization_id");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO platform_event_outbox (message_key,aggregate_type,topic,"
                + "event_body,created_at) VALUES (?,'ATTEMPT','challenges.events','{}',now())", attempt))
                .hasStackTraceContaining("ck_platform_event_outbox_org_unless_catalog");
    }

    @Test
    void v109AllowsAnEventWithoutOrganizationOnlyForTheCatalogAggregate() {
        String schema = "v109_catalog_only";
        JdbcTemplate jdbc = database(schema);
        flyway(jdbc, schema, "latest").migrate();

        jdbc.update("INSERT INTO platform_event_outbox (message_key,aggregate_type,topic,event_body,created_at) "
                + "VALUES ('T05_PRACTICES','CATALOG','challenges.events','{}',now())");

        assertThat(jdbc.queryForObject("SELECT organization_id IS NULL FROM platform_event_outbox "
                + "WHERE message_key = 'T05_PRACTICES'", Boolean.class)).isTrue();
        for (String aggregate : List.of("ATTEMPT", "CHALLENGE")) {
            assertThatThrownBy(() -> jdbc.update("INSERT INTO platform_event_outbox (message_key,aggregate_type,"
                    + "topic,event_body,created_at) VALUES ('k',?,'challenges.events','{}',now())", aggregate))
                    .hasStackTraceContaining("ck_platform_event_outbox_org_unless_catalog");
        }
    }

    @Test
    void anExistingV84UpgradeKeepsTheFirstGradedCorrectionOfEachAttemptAsItsPublishedGrade() {
        JdbcTemplate jdbc = database("upgrade_v84_published_grades");
        Flyway baseline = flyway(jdbc, "upgrade_v84_published_grades", "84");
        assertThat(baseline.migrate().migrationsExecuted).isPositive();
        String challenge = challenge(jdbc);
        String laterGraded = attempt(jdbc, challenge);
        correction(jdbc, laterGraded, "ERROR", null, false, "2026-01-01T10:00:00Z");
        correction(jdbc, laterGraded, "COMPLETED", null, false, "2026-01-01T10:01:00Z");
        UUID firstGrade = correction(jdbc, laterGraded, "COMPLETED", "70.50", false, "2026-01-01T10:02:00Z");
        correction(jdbc, laterGraded, "COMPLETED", "90.00", false, "2026-01-01T10:03:00Z");
        String noCompile = attempt(jdbc, challenge);
        correction(jdbc, noCompile, "COMPLETED", "80.00", true, "2026-01-01T10:00:00Z");
        UUID failedBuild = correction(jdbc, noCompile, "NO_COMPILE", "15.00", false, "2026-01-01T10:01:00Z");
        String ungraded = attempt(jdbc, challenge);
        correction(jdbc, ungraded, "ERROR", null, false, "2026-01-01T10:00:00Z");
        correction(jdbc, ungraded, "COMPLETED", "60.00", true, "2026-01-01T10:01:00Z");

        Flyway upgrade = flyway(jdbc, "upgrade_v84_published_grades", HISTORICAL_TARGET);
        int pending = upgrade.info().pending().length;
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(pending);
        upgrade.validate();

        assertThat(publishedGrade(jdbc, laterGraded)).containsEntry("status", "COMPLETED")
                .containsEntry("quality", new BigDecimal("70.50")).containsEntry("correction_id", firstGrade);
        assertThat(publishedGrade(jdbc, noCompile)).containsEntry("status", "NO_COMPILE")
                .containsEntry("quality", new BigDecimal("0.00")).containsEntry("correction_id", failedBuild);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_published_grades WHERE attempt_id = ?",
                Integer.class, ungraded)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"100.01", "-0.01"})
    void aV84InvalidFirstGradeDoesNotBlockUpgradeOrUseALaterCorrection(String invalidQuality) {
        String schema = invalidQuality.startsWith("-") ? "upgrade_v84_negative_grade" : "upgrade_v84_overflow_grade";
        JdbcTemplate jdbc = database(schema);
        flyway(jdbc, schema, "84").migrate();
        String challenge = challenge(jdbc);
        String invalidAttempt = attempt(jdbc, challenge);
        correction(jdbc, invalidAttempt, "COMPLETED", invalidQuality, false, "2026-01-01T10:00:00Z");
        correction(jdbc, invalidAttempt, "COMPLETED", "80.00", false, "2026-01-01T10:01:00Z");
        String validAttempt = attempt(jdbc, challenge);
        String boundary = invalidQuality.startsWith("-") ? "0.00" : "100.00";
        UUID firstValid = correction(jdbc, validAttempt, "COMPLETED", boundary, false, "2026-01-01T10:00:00Z");
        correction(jdbc, validAttempt, "COMPLETED", invalidQuality, false, "2026-01-01T10:01:00Z");
        String noCompile = attempt(jdbc, challenge);
        UUID failedBuild = correction(jdbc, noCompile, "NO_COMPILE", invalidQuality, false, "2026-01-01T10:00:00Z");
        String originalQuery = "SELECT engine_correction_id, quality, status, evidence_only FROM engine_corrections "
                + "ORDER BY engine_correction_id";
        var originalCorrections = jdbc.queryForList(originalQuery);
        var originalHistory = history(jdbc);

        Flyway upgrade = flyway(jdbc, schema, HISTORICAL_TARGET);
        assertThat(upgrade.migrate().migrationsExecuted).isPositive();
        upgrade.validate();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_published_grades WHERE attempt_id = ?",
                Integer.class, invalidAttempt)).isZero();
        assertThat(publishedGrade(jdbc, validAttempt)).containsEntry("quality", new BigDecimal(boundary))
                .containsEntry("correction_id", firstValid);
        assertThat(publishedGrade(jdbc, noCompile)).containsEntry("quality", new BigDecimal("0.00"))
                .containsEntry("correction_id", failedBuild);
        assertThat(jdbc.queryForList(originalQuery)).isEqualTo(originalCorrections);
        assertThat(history(jdbc)).containsAll(originalHistory);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO attempt_published_grades "
                + "(attempt_id, status, quality, published_at) VALUES (?, 'COMPLETED', ?, now())",
                invalidAttempt, new BigDecimal(invalidQuality)))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(upgrade.migrate().migrationsExecuted).isZero();
    }

    @Test
    void anExistingV85UpgradeAddsApprovalsWithoutApprovingRubricsOrRepinningAttempts() {
        JdbcTemplate jdbc = database("upgrade_v85_prompt_approval");
        flyway(jdbc, "upgrade_v85_prompt_approval", "85").migrate();
        String challenge = challenge(jdbc);
        String attempt = attempt(jdbc, challenge);
        UUID version = UUID.randomUUID();
        jdbc.update("INSERT INTO llm_grading_versions VALUES (?, ?, 1, 'practical-grading-v1', '{}', now())", version, challenge);
        jdbc.update("UPDATE practical_challenges SET llm_grading_version_id = ?, grading_evaluator = 'LLM' "
                + "WHERE practical_challenge_id = ?", version, challenge);
        jdbc.update("UPDATE attempts SET llm_grading_version_id = ?, grading_evaluator = 'LLM' WHERE attempt_id = ?", version, attempt);
        var before = jdbc.queryForMap("SELECT llm_grading_version_id, grading_evaluator FROM attempts WHERE attempt_id = ?", attempt);
        var beforeHistory = history(jdbc);

        Flyway upgrade = flyway(jdbc, "upgrade_v85_prompt_approval", HISTORICAL_TARGET);
        int pending = upgrade.info().pending().length;
        assertThat(pending).isPositive();
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(pending);
        upgrade.validate();

        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo(HISTORICAL_TARGET);
        assertThat(upgrade.info().pending()).isEmpty();
        assertThat(history(jdbc)).containsAll(beforeHistory);
        assertThat(jdbc.queryForMap("SELECT llm_grading_version_id, grading_evaluator FROM attempts WHERE attempt_id = ?", attempt))
                .isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM llm_grading_prompt_approvals", Integer.class)).isZero();
        jdbc.update("INSERT INTO llm_grading_prompt_approvals VALUES (?, ?, 'teacher', now())", version, "a".repeat(64));
        assertThatThrownBy(() -> jdbc.update("INSERT INTO llm_grading_prompt_approvals VALUES (?, ?, 'teacher', now())",
                version, "a".repeat(64))).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO llm_grading_prompt_approvals VALUES (?, ?, 'teacher', now())",
                UUID.randomUUID(), "a".repeat(64))).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(upgrade.migrate().migrationsExecuted).isZero();
    }

    private static Map<String, Object> publishedGrade(JdbcTemplate jdbc, String attempt) {
        return jdbc.queryForMap("SELECT status, quality, correction_id FROM attempt_published_grades "
                + "WHERE attempt_id = ?", attempt);
    }

    @Test
    void upgradeFromV85AddsOnlyEmptyAuthoringTablesAndNeverRepinsHistoricalAttempts() {
        JdbcTemplate jdbc = database("upgrade_v85_grading_plan");
        flyway(jdbc, "upgrade_v85_grading_plan", "85").migrate();
        String challenge = challenge(jdbc);
        String attempt = attempt(jdbc, challenge);
        Map<String, Object> before = jdbc.queryForMap("SELECT * FROM attempts WHERE attempt_id=?", attempt);

        assertThat(flyway(jdbc, "upgrade_v85_grading_plan", HISTORICAL_TARGET).migrate().migrationsExecuted).isEqualTo(23);

        Map<String, Object> after = jdbc.queryForMap("SELECT * FROM attempts WHERE attempt_id=?", attempt);
        // V97 adds the durable plan_owned marker; no pre-existing column of a historical row changes.
        assertThat(after).containsAllEntriesOf(before);
        assertThat(after.get("plan_owned")).isEqualTo(false);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM grading_plan_versions", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM grading_plan_selections", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM grading_plan_items", Integer.class)).isZero();
    }

    @Test
    void gradingPlanConstraintsEnforceOwnershipLogicalUniquenessAndNumericRanges() {
        JdbcTemplate jdbc = database("grading_plan_constraints");
        flyway(jdbc, "grading_plan_constraints", "latest").migrate();
        String challenge = challenge(jdbc);
        String foreign = challenge(jdbc);
        UUID version = gradingPlan(jdbc, challenge);

        jdbc.update("INSERT INTO grading_plan_selections (challenge_id,candidate_version_id) VALUES (?,?)", challenge, version);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO grading_plan_selections (challenge_id,candidate_version_id) VALUES (?,?)",
                foreign, version)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        for (String weight : List.of("0", "100.01", "-1")) {
            assertThatThrownBy(() -> jdbc.update("INSERT INTO grading_plan_items "
                    + "(id,plan_version_id,item_id,source,weight,priority) VALUES (?,?,?,'DETERMINISTIC',?,1)",
                    UUID.randomUUID(), version, "invalid_weight", new BigDecimal(weight)))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }
        assertThatThrownBy(() -> jdbc.update("INSERT INTO grading_plan_items "
                + "(id,plan_version_id,item_id,source,weight,priority) VALUES (?,?,?,'DETERMINISTIC',100,0)",
                UUID.randomUUID(), version, "invalid_priority"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO grading_plan_items "
                + "(id,plan_version_id,item_id,source,weight,priority,minimum) VALUES (?,?,?,'DETERMINISTIC',100,1,101)",
                UUID.randomUUID(), version, "invalid_minimum"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        jdbc.update("INSERT INTO grading_plan_items (id,plan_version_id,item_id,source,weight,priority) "
                + "VALUES (?,?,?,'DETERMINISTIC',100,1)", UUID.randomUUID(), version, "tests");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO grading_plan_items (id,plan_version_id,item_id,source,weight,priority) "
                + "VALUES (?,?,?,'NON_DETERMINISTIC',100,1)", UUID.randomUUID(), version, "tests"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    void durableRunForeignKeysRejectForeignPinsExecutionsItemsAndUnresolvedScores() {
        JdbcTemplate jdbc = database("grading_plan_run_integrity");
        flyway(jdbc, "grading_plan_run_integrity", "latest").migrate();
        String owner = challenge(jdbc);
        String foreign = challenge(jdbc);
        UUID plan = gradingPlan(jdbc, owner);
        UUID foreignPlan = gradingPlan(jdbc, foreign);
        String attempt = attempt(jdbc, owner);
        String foreignAttempt = attempt(jdbc, foreign);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO grading_plan_attempt_pins "
                + "(attempt_id,challenge_id,plan_version_id,created_at) VALUES (?,?,?,now())", attempt, owner, foreignPlan))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        jdbc.update("INSERT INTO grading_plan_attempt_pins (attempt_id,challenge_id,plan_version_id,created_at) "
                + "VALUES (?,?,?,now())", attempt, owner, plan);
        UUID foreignExecution = gradingExecution(jdbc, foreignAttempt);
        UUID run = UUID.randomUUID();
        assertThatThrownBy(() -> gradingRun(jdbc, run, attempt, plan, foreignExecution))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        gradingRun(jdbc, run, attempt, plan, gradingExecution(jdbc, attempt));
        jdbc.update("INSERT INTO grading_plan_items (id,plan_version_id,item_id,source,weight,priority) "
                + "VALUES (?,?,?,'DETERMINISTIC',100,1)", UUID.randomUUID(), plan, "tests");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO grading_plan_run_items "
                + "(operation_id,run_id,plan_version_id,item_id,state) VALUES (?,?,?,'tests','WAITING_TIER')",
                UUID.randomUUID(), run, foreignPlan)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO grading_plan_run_items "
                + "(operation_id,run_id,plan_version_id,item_id,state) VALUES (?,?,?,'absent','WAITING_TIER')",
                UUID.randomUUID(), run, plan)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        for (String state : List.of("EVALUATED", "RUNNING")) {
            assertThatThrownBy(() -> jdbc.update("INSERT INTO grading_plan_run_items "
                    + "(operation_id,run_id,plan_version_id,item_id,state) VALUES (?,?,?,'tests',?)",
                    UUID.randomUUID(), run, plan, state)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }
        assertThatThrownBy(() -> jdbc.update("INSERT INTO grading_plan_run_items "
                + "(operation_id,run_id,plan_version_id,item_id,state,score) VALUES (?,?,?,'tests','WAITING_TIER',0)",
                UUID.randomUUID(), run, plan)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        // V104: a criterion with nothing to measure is a stored state, and it never carries a score.
        assertThatThrownBy(() -> jdbc.update("INSERT INTO grading_plan_run_items "
                + "(operation_id,run_id,plan_version_id,item_id,state,score) VALUES (?,?,?,'tests','NOT_APPLICABLE',0)",
                UUID.randomUUID(), run, plan)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        UUID notApplicable = UUID.randomUUID();
        jdbc.update("INSERT INTO grading_plan_run_items (operation_id,run_id,plan_version_id,item_id,state,reason) "
                + "VALUES (?,?,?,'tests','NOT_APPLICABLE','NOTHING_TO_MEASURE')", notApplicable, run, plan);
        assertThat(jdbc.queryForObject("SELECT state FROM grading_plan_run_items WHERE operation_id = ?", String.class,
                notApplicable)).isEqualTo("NOT_APPLICABLE");
        jdbc.update("DELETE FROM grading_plan_run_items WHERE operation_id = ?", notApplicable);
        // V104: the run-level review cause is nullable and bounded to 32 characters.
        assertThat(jdbc.queryForObject("SELECT review_reason FROM grading_plan_runs WHERE run_id = ?", String.class, run)).isNull();
        jdbc.update("UPDATE grading_plan_runs SET review_reason = 'GRADE_NOT_REPRESENTABLE' WHERE run_id = ?", run);
        assertThat(jdbc.queryForObject("SELECT review_reason FROM grading_plan_runs WHERE run_id = ?", String.class, run))
                .isEqualTo("GRADE_NOT_REPRESENTABLE");
        assertThatThrownBy(() -> jdbc.update("UPDATE grading_plan_runs SET review_reason = ? WHERE run_id = ?",
                "X".repeat(33), run)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        jdbc.update("INSERT INTO grading_plan_run_items (operation_id,run_id,plan_version_id,item_id,state,score) "
                + "VALUES (?,?,?,'tests','EVALUATED',80)", UUID.randomUUID(), run, plan);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO grading_plan_run_items "
                + "(operation_id,run_id,plan_version_id,item_id,state,score) VALUES (?,?,?,'tests','EVALUATED',90)",
                UUID.randomUUID(), run, plan)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    void projectionForeignKeysBindTheOriginalLlmItemAndBothChallengeOwners() {
        JdbcTemplate jdbc = database("grading_plan_projection_integrity");
        flyway(jdbc, "grading_plan_projection_integrity", "latest").migrate();
        String owner = challenge(jdbc);
        String foreign = challenge(jdbc);
        UUID plan = gradingPlan(jdbc, owner);
        UUID rubric = UUID.randomUUID();
        UUID foreignRubric = UUID.randomUUID();
        jdbc.update("INSERT INTO llm_grading_versions VALUES (?, ?, 1, 'practical-grading-v1', '{}', now())", rubric, owner);
        jdbc.update("INSERT INTO llm_grading_versions VALUES (?, ?, 1, 'practical-grading-v1', '{}', now())", foreignRubric, foreign);
        jdbc.update("INSERT INTO grading_plan_items (id,plan_version_id,item_id,source,weight,priority) "
                + "VALUES (?,?,?,'NON_DETERMINISTIC',50,1)", UUID.randomUUID(), plan, "design");
        jdbc.update("INSERT INTO grading_plan_items (id,plan_version_id,item_id,source,weight,priority) "
                + "VALUES (?,?,?,'DETERMINISTIC',50,1)", UUID.randomUUID(), plan, "tests");
        for (String item : List.of("tests", "missing")) {
            assertThatThrownBy(() -> projection(jdbc, plan, owner, item, rubric))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }
        assertThatThrownBy(() -> projection(jdbc, plan, foreign, "design", foreignRubric))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> projection(jdbc, plan, owner, "design", foreignRubric))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        projection(jdbc, plan, owner, "design", rubric);
        assertThatThrownBy(() -> projection(jdbc, plan, owner, "design", rubric))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM llm_grading_prompt_approvals", Integer.class)).isZero();
    }

    private static void projection(JdbcTemplate jdbc, UUID plan, String owner, String item, UUID rubric) {
        jdbc.update("INSERT INTO grading_plan_llm_projections "
                + "(projection_id,plan_version_id,challenge_id,item_id,source,llm_grading_version_id) "
                + "VALUES (?,?,?,?,'NON_DETERMINISTIC',?)", UUID.randomUUID(), plan, owner, item, rubric);
    }

    @Test
    void v93RetainsLegacyInferenceOwnershipAndAcceptsUnchangedLegacyWriters() {
        JdbcTemplate jdbc = database("upgrade_v92_inference_owner");
        flyway(jdbc, "upgrade_v92_inference_owner", "92").migrate();
        String owner = challenge(jdbc);
        String attempt = attempt(jdbc, owner);
        UUID rubric = UUID.randomUUID();
        jdbc.update("INSERT INTO llm_grading_versions VALUES (?, ?, 1, 'practical-grading-v1', '{}', now())", rubric, owner);
        jdbc.update("UPDATE attempts SET llm_grading_version_id=? WHERE attempt_id=?", rubric, attempt);
        UUID execution = gradingExecution(jdbc, attempt);
        UUID original = UUID.randomUUID();
        legacyInference(jdbc, original, attempt, owner, rubric, execution);
        var before = jdbc.queryForMap("SELECT inference_id,input_snapshot,state,payload_hash,generation FROM llm_grading_inferences "
                + "WHERE inference_id=?", original);
        assertThat(flyway(jdbc, "upgrade_v92_inference_owner", HISTORICAL_TARGET).migrate().migrationsExecuted).isEqualTo(16);
        assertThat(jdbc.queryForMap("SELECT inference_id,input_snapshot,state,payload_hash,generation FROM llm_grading_inferences "
                + "WHERE inference_id=?", original)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT legacy_rubric_version_id FROM llm_grading_inferences WHERE inference_id=?",
                UUID.class, original)).isEqualTo(rubric);
        assertThatThrownBy(() -> privateLlmResult(jdbc, original, 90)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> legacyInference(jdbc, UUID.randomUUID(), attempt, owner, rubric, execution))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        String next = attempt(jdbc, owner);
        UUID nextExecution = gradingExecution(jdbc, next);
        assertThatThrownBy(() -> legacyInference(jdbc, UUID.randomUUID(), next, owner, rubric, nextExecution))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        jdbc.update("UPDATE attempts SET llm_grading_version_id=? WHERE attempt_id=?", rubric, next);
        legacyInference(jdbc, UUID.randomUUID(), next, owner, rubric, nextExecution);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM llm_grading_inferences", Integer.class)).isEqualTo(2);
    }

    @Test
    void independentItemInferencesRequireCompleteOriginalOperationProjectionAndFrozenRunOwnership() {
        JdbcTemplate jdbc = database("plan_inference_integrity");
        flyway(jdbc, "plan_inference_integrity", "latest").migrate();
        String owner = challenge(jdbc);
        String attempt = attempt(jdbc, owner);
        UUID plan = gradingPlan(jdbc, owner);
        jdbc.update("INSERT INTO grading_plan_attempt_pins (attempt_id,challenge_id,plan_version_id,created_at) VALUES (?,?,?,now())",
                attempt, owner, plan);
        UUID execution = gradingExecution(jdbc, attempt);
        UUID run = UUID.randomUUID();
        gradingRun(jdbc, run, attempt, plan, execution);
        UUID quality = UUID.randomUUID();
        UUID clarity = UUID.randomUUID();
        UUID qualityRubric = planInferenceItem(jdbc, plan, owner, run, quality, "quality", 1);
        UUID clarityRubric = planInferenceItem(jdbc, plan, owner, run, clarity, "clarity", 2);
        planInference(jdbc, quality, attempt, owner, qualityRubric, execution, run, plan, "quality", quality);
        planInference(jdbc, clarity, attempt, owner, clarityRubric, execution, run, plan, "clarity", clarity);
        assertThatThrownBy(() -> privateLlmResult(jdbc, UUID.randomUUID(), 90)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> privateLlmResult(jdbc, quality, 101)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        privateLlmResult(jdbc, clarity, 80);
        assertThatThrownBy(() -> privateLlmResult(jdbc, clarity, 90)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(jdbc.queryForList("SELECT generation FROM llm_grading_inferences", Integer.class)).containsExactly(1, 1);
        assertThat(jdbc.queryForObject("SELECT count(legacy_rubric_version_id) FROM llm_grading_inferences", Integer.class)).isZero();
        jdbc.update("DELETE FROM llm_grading_inferences WHERE inference_id=?", quality);
        assertThatThrownBy(() -> planInference(jdbc, quality, attempt, owner, clarityRubric, execution, run, plan, "quality", quality))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> planInference(jdbc, UUID.randomUUID(), attempt, owner, qualityRubric, execution, run, plan, "quality", quality))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> planInference(jdbc, quality, attempt, owner, qualityRubric, execution, run, plan, "clarity", quality))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> planInference(jdbc, quality, attempt, owner, qualityRubric, execution, null, plan, "quality", quality))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> planInference(jdbc, quality, attempt, owner, qualityRubric, execution, UUID.randomUUID(), plan, "quality", quality))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        planInference(jdbc, quality, attempt, owner, qualityRubric, execution, run, plan, "quality", quality);
        assertThatThrownBy(() -> jdbc.update("UPDATE llm_grading_inferences SET generation=2 WHERE inference_id=?", quality))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE llm_grading_inferences SET submitted_sha=? WHERE inference_id=?", "b".repeat(40), quality))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    void v95PreservesLegacyFeedbackAndRequiresTheRealGlobalAttemptAndPlanOwner() {
        JdbcTemplate jdbc = database("upgrade_v94_global_feedback");
        flyway(jdbc, "upgrade_v94_global_feedback", "94").migrate();
        String owner = challenge(jdbc);
        String legacyAttempt = attempt(jdbc, owner);
        UUID rubric = UUID.randomUUID();
        jdbc.update("INSERT INTO llm_grading_versions VALUES (?, ?, 1, 'practical-grading-v1', '{}', now())", rubric, owner);
        jdbc.update("UPDATE attempts SET llm_grading_version_id=? WHERE attempt_id=?", rubric, legacyAttempt);
        UUID inference = UUID.randomUUID();
        legacyInference(jdbc, inference, legacyAttempt, owner, rubric, gradingExecution(jdbc, legacyAttempt));
        jdbc.update("INSERT INTO llm_grading_feedback (feedback_id,attempt_id,grade,grade_details,published_content,revision,published_at) "
                + "VALUES (?,?,90,'[]','{}',1,now())", inference, legacyAttempt);
        var before = jdbc.queryForMap("SELECT feedback_id,attempt_id,grade,published_content FROM llm_grading_feedback WHERE feedback_id=?", inference);
        assertThat(flyway(jdbc, "upgrade_v94_global_feedback", HISTORICAL_TARGET).migrate().migrationsExecuted).isEqualTo(14);
        assertThat(jdbc.queryForMap("SELECT feedback_id,attempt_id,grade,published_content FROM llm_grading_feedback WHERE feedback_id=?", inference))
                .isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT legacy_inference_id FROM llm_grading_feedback WHERE feedback_id=?", UUID.class, inference)).isEqualTo(inference);
        String attempt = attempt(jdbc, owner);
        UUID plan = gradingPlan(jdbc, owner);
        jdbc.update("INSERT INTO grading_plan_attempt_pins (attempt_id,challenge_id,plan_version_id,created_at) VALUES (?,?,?,now())", attempt, owner, plan);
        UUID run = UUID.randomUUID();
        gradingRun(jdbc, run, attempt, plan, gradingExecution(jdbc, attempt));
        assertThatThrownBy(() -> academicFeedback(jdbc, run, attempt, null)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> academicFeedback(jdbc, run, attempt, run)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> globalPublication(jdbc, run, legacyAttempt, plan)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> globalPublication(jdbc, run, attempt, UUID.randomUUID())).isInstanceOf(DataAccessException.class);
        globalPublication(jdbc, run, attempt, plan);
        assertThatThrownBy(() -> academicFeedback(jdbc, UUID.randomUUID(), attempt, run)).isInstanceOf(DataAccessException.class);
        academicFeedback(jdbc, run, attempt, run);
        assertThat(jdbc.queryForObject("SELECT legacy_inference_id FROM llm_grading_feedback WHERE feedback_id=?", UUID.class, run)).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM llm_grading_inferences", Integer.class)).isEqualTo(1);
        String next = attempt(jdbc, owner);
        jdbc.update("UPDATE attempts SET llm_grading_version_id=? WHERE attempt_id=?", rubric, next);
        UUID nextInference = UUID.randomUUID();
        legacyInference(jdbc, nextInference, next, owner, rubric, gradingExecution(jdbc, next));
        academicFeedback(jdbc, nextInference, next, null);
        assertThatThrownBy(() -> academicFeedback(jdbc, UUID.randomUUID(), attempt(jdbc, owner), null)).isInstanceOf(DataAccessException.class);
    }

    @Test
    void v97AllowsAPlanOwnedModelAttemptAndStillRejectsTheLegacyOne() {
        JdbcTemplate jdbc = database("upgrade_v96_plan_owned_attempt");
        flyway(jdbc, "upgrade_v96_plan_owned_attempt", "96").migrate();
        String challenge = challenge(jdbc);
        String legacy = attempt(jdbc, challenge);

        assertThat(flyway(jdbc, "upgrade_v96_plan_owned_attempt", HISTORICAL_TARGET).migrate().migrationsExecuted)
                .isEqualTo(12);
        assertThat(jdbc.queryForObject("SELECT plan_owned FROM attempts WHERE attempt_id = ?", Boolean.class, legacy))
                .as("an attempt stored before V97 is not retroactively plan-owned").isFalse();
        assertThat(jdbc.queryForObject("SELECT pg_get_constraintdef(oid) FROM pg_constraint "
                + "WHERE conname = 'ck_attempt_llm_evaluator_rubric' AND connamespace = current_schema()::regnamespace",
                String.class)).contains("plan_owned");

        assertThatThrownBy(() -> modelAttempt(jdbc, challenge, false))
                .as("a legacy LLM attempt without rubric or plan stays rejected")
                .isInstanceOf(DataAccessException.class);

        String planOwned = modelAttempt(jdbc, challenge, true);
        assertThat(jdbc.queryForObject("SELECT plan_owned FROM attempts WHERE attempt_id = ?", Boolean.class, planOwned))
                .isTrue();
    }

    private static String modelAttempt(JdbcTemplate jdbc, String challenge, boolean planOwned) {
        String id = UUID.randomUUID().toString();
        if (hasOrganization(jdbc, "attempts")) {
            jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime,"
                    + " grading_evaluator, plan_owned, organization_id) SELECT ?, practical_challenge_id, "
                    + "'https://example.invalid/attempt', now(), 'LLM', ?, organization_id FROM practical_challenges "
                    + "WHERE practical_challenge_id = ?", id, planOwned, challenge);
        } else {
            jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime,"
                    + " grading_evaluator, plan_owned) VALUES (?, ?, 'https://example.invalid/attempt', now(), 'LLM', ?)",
                    id, challenge, planOwned);
        }
        return id;
    }

    private static void globalPublication(JdbcTemplate jdbc, UUID run, String attempt, UUID plan) {
        jdbc.update("INSERT INTO grading_plan_publications (run_id,attempt_id,plan_version_id,automatic_grade,result_content,published_at) "
                + "VALUES (?,?,?,90,'{}',now())", run, attempt, plan);
    }

    private static void academicFeedback(JdbcTemplate jdbc, UUID id, String attempt, UUID run) {
        jdbc.update("INSERT INTO llm_grading_feedback (feedback_id,attempt_id,grade,grade_details,published_content,revision,published_at,plan_run_id) "
                + "VALUES (?,?,90,'[]','{}',1,now(),?)", id, attempt, run);
    }

    private static void privateLlmResult(JdbcTemplate jdbc, UUID operation, int score) {
        jdbc.update("INSERT INTO grading_plan_llm_results (operation_id,score,feedback_content,approved_comment_count,accepted_at) "
                + "VALUES (?,?,'{}',0,now())", operation, score);
    }

    private static UUID planInferenceItem(JdbcTemplate jdbc, UUID plan, String owner, UUID run, UUID operation, String item, int number) {
        UUID rubric = UUID.randomUUID();
        jdbc.update("INSERT INTO llm_grading_versions VALUES (?, ?, ?, 'practical-grading-v1', '{}', now())", rubric, owner, number);
        jdbc.update("INSERT INTO grading_plan_items (id,plan_version_id,item_id,source,weight,priority) "
                + "VALUES (?,?,?,'NON_DETERMINISTIC',50,1)", UUID.randomUUID(), plan, item);
        projection(jdbc, plan, owner, item, rubric);
        jdbc.update("INSERT INTO grading_plan_run_items (operation_id,run_id,plan_version_id,item_id,state) "
                + "VALUES (?,?,?,?,'WAITING_EXTERNAL')", operation, run, plan, item);
        return rubric;
    }

    private static void legacyInference(JdbcTemplate jdbc, UUID id, String attempt, String owner, UUID rubric, UUID execution) {
        jdbc.update("INSERT INTO llm_grading_inferences (inference_id,attempt_id,practical_challenge_id,llm_grading_version_id,execution_id,"
                + "submitted_sha,sandbox_execution_id,payload_hash,input_snapshot,prompt_template_version,system_instructions,prompt_input_json,"
                + "output_schema_json,state,created_at,updated_at) VALUES (?,?,?,?,?,?,'sandbox',?,'{}','practical-grading-v1','policy','{}','{}',"
                + "'PREPARED',now(),now())", id, attempt, owner, rubric, execution, "a".repeat(40), "a".repeat(64));
    }

    private static void planInference(JdbcTemplate jdbc, UUID id, String attempt, String owner, UUID rubric, UUID execution,
            UUID run, UUID plan, String item, UUID operation) {
        jdbc.update("INSERT INTO llm_grading_inferences (inference_id,attempt_id,practical_challenge_id,llm_grading_version_id,execution_id,"
                + "submitted_sha,sandbox_execution_id,payload_hash,input_snapshot,prompt_template_version,system_instructions,prompt_input_json,"
                + "output_schema_json,state,created_at,updated_at,plan_run_id,plan_version_id,plan_item_id,plan_operation_id) "
                + "VALUES (?,?,?,?,?,?,'sandbox',?,'{}','practical-grading-v1','policy','{}','{}','PREPARED',now(),now(),?,?,?,?)",
                id, attempt, owner, rubric, execution, "a".repeat(40), "a".repeat(64), run, plan, item, operation);
    }

    private static UUID gradingExecution(JdbcTemplate jdbc, String attempt) {
        UUID execution = UUID.randomUUID();
        jdbc.update("INSERT INTO executions (execution_id,attempt_id,type,status,creation_datetime,cheating_suspected) "
                + "VALUES (?,?,'SUBMIT','DONE',now(),false)", execution, attempt);
        return execution;
    }

    private static void gradingRun(JdbcTemplate jdbc, UUID run, String attempt, UUID plan, UUID execution) {
        jdbc.update("INSERT INTO grading_plan_runs (run_id,attempt_id,plan_version_id,execution_id,submitted_sha,state,created_at) "
                + "VALUES (?,?,?,?,?,'WAITING',now())", run, attempt, plan, execution, "a".repeat(40));
    }

    @Test
    void v101KeepsExistingProfilesAndEnforcesASingleOwnerScope() {
        JdbcTemplate jdbc = database("upgrade_v100_profile_library");
        flyway(jdbc, "upgrade_v100_profile_library", "100").migrate();
        String challenge = challenge(jdbc);
        int before = jdbc.queryForObject("SELECT count(*) FROM evaluation_profiles", Integer.class);

        assertThat(flyway(jdbc, "upgrade_v100_profile_library", HISTORICAL_TARGET).migrate().migrationsExecuted).isEqualTo(8);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM evaluation_profiles", Integer.class)).isEqualTo(before + 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evaluation_profiles WHERE name='csharp-correctness'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evaluation_profiles "
                + "WHERE owner_professor_id IS NOT NULL OR library_name IS NOT NULL", Integer.class)).isZero();
        String insert = "INSERT INTO evaluation_profiles (evaluation_profile_id,name,version,is_active,language,"
                + "style_checks,owner_challenge_id,owner_professor_id,library_name) "
                + "VALUES (?,?,1,true,'JAVA','NAMING',?,?,?)";
        jdbc.update(insert, UUID.randomUUID(), "library-a", null, "professor-1", "Mine");
        jdbc.update(insert, UUID.randomUUID(), "library-b", null, "professor-2", "Mine");
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), "both", challenge, "professor-1", "Both"))
                .as("a profile has either a challenge or a professor owner").isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), "unnamed", null, "professor-1", null))
                .as("a library profile needs its display name").isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), "orphan-name", null, null, "Orphan"))
                .as("a display name needs a professor owner").isInstanceOf(DataAccessException.class);
    }

    @Test
    void v101ActiveLibraryNamesAreUniquePerProfessorIgnoringCase() {
        JdbcTemplate jdbc = database("v101_library_names");
        flyway(jdbc, "v101_library_names", "latest").migrate();
        String insert = "INSERT INTO evaluation_profiles (evaluation_profile_id,name,version,is_active,language,"
                + "style_checks,owner_professor_id,library_name) VALUES (?,?,1,?,'JAVA','NAMING',?,?)";
        UUID first = UUID.randomUUID();
        jdbc.update(insert, first, "library-" + first, true, "professor-1", "Algorithms");

        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), "library-dup", true, "professor-1", "ALGORITHMS"))
                .as("the same active name, ignoring case, for one professor").isInstanceOf(DataAccessException.class)
                .hasMessageContaining("uq_rubric_library_name");

        jdbc.update(insert, UUID.randomUUID(), "library-other", true, "professor-2", "algorithms");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evaluation_profiles WHERE lower(library_name) = 'algorithms'",
                Integer.class)).as("two professors may share a name").isEqualTo(2);

        jdbc.update("UPDATE evaluation_profiles SET is_active = false WHERE evaluation_profile_id = ?", first);
        jdbc.update(insert, UUID.randomUUID(), "library-reuse", true, "professor-1", "Algorithms");
        jdbc.update(insert, UUID.randomUUID(), "library-old-2", false, "professor-1", "Algorithms");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evaluation_profiles "
                + "WHERE owner_professor_id = 'professor-1' AND lower(library_name) = 'algorithms'", Integer.class))
                .as("a retired name can be reused and several retired rows may share it").isEqualTo(3);
    }

    @Test
    void v102AddsTheTemplateTableWithoutTouchingExistingGradingPlans() {
        JdbcTemplate jdbc = database("upgrade_v101_plan_templates");
        flyway(jdbc, "upgrade_v101_plan_templates", "101").migrate();
        UUID plan = gradingPlan(jdbc, challenge(jdbc));
        assertThat(jdbc.queryForObject("SELECT to_regclass('grading_plan_templates') IS NOT NULL", Boolean.class)).isFalse();

        Flyway upgrade = flyway(jdbc, "upgrade_v101_plan_templates", HISTORICAL_TARGET);
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(7);
        upgrade.validate();

        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo(HISTORICAL_TARGET);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM grading_plan_templates", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM grading_plan_versions WHERE plan_version_id = ?",
                Integer.class, plan)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname = current_schema() "
                + "AND tablename = 'grading_plan_templates' ORDER BY indexname", String.class))
                .containsExactly("grading_plan_templates_pkey", "ix_grading_plan_templates_owner",
                        "uq_grading_plan_template_name");
        assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns WHERE table_schema = "
                + "current_schema() AND table_name = 'grading_plan_templates' AND column_name = 'owner_professor_id'",
                String.class)).isEqualTo("NO");
        assertThat(jdbc.queryForObject("SELECT character_maximum_length FROM information_schema.columns "
                + "WHERE table_schema = current_schema() AND table_name = 'grading_plan_templates' "
                + "AND column_name = 'name'", Integer.class)).isEqualTo(100);
    }

    @Test
    void v102TemplateNamesAreUniquePerProfessorIgnoringCaseAndFreedByDeleting() {
        JdbcTemplate jdbc = database("v102_template_names");
        flyway(jdbc, "v102_template_names", "latest").migrate();
        String insert = "INSERT INTO grading_plan_templates (template_id,owner_professor_id,name,language,document_content,"
                + "created_at,updated_at) VALUES (?,?,?,'JAVA','{}',now(),now())";
        UUID first = UUID.randomUUID();
        jdbc.update(insert, first, "professor-1", "Algorithms");

        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), "professor-1", "ALGORITHMS"))
                .as("the same name, ignoring case, for one professor").isInstanceOf(DataAccessException.class)
                .hasMessageContaining("uq_grading_plan_template_name");
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), "professor-1", "Algorithms"))
                .as("the exact same name").isInstanceOf(DataAccessException.class);

        jdbc.update(insert, UUID.randomUUID(), "professor-2", "algorithms");
        jdbc.update(insert, UUID.randomUUID(), "professor-1", "Other");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM grading_plan_templates WHERE lower(name) = 'algorithms'",
                Integer.class)).as("two professors may share a name").isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM grading_plan_templates WHERE owner_professor_id = "
                + "'professor-1'", Integer.class)).as("per-professor counts for the 50 template cap").isEqualTo(2);

        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), "professor-3", "   "))
                .as("a blank name").isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), "professor-3", "x".repeat(101)))
                .as("a name longer than 100 characters").isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), null, "Orphan"))
                .as("a template always has an owner").isInstanceOf(DataAccessException.class);

        jdbc.update("DELETE FROM grading_plan_templates WHERE template_id = ?", first);
        jdbc.update(insert, UUID.randomUUID(), "professor-1", "ALGORITHMS");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM grading_plan_templates WHERE owner_professor_id = "
                + "'professor-1' AND lower(name) = 'algorithms'", Integer.class))
                .as("a deleted name can be reused").isEqualTo(1);
    }

    private static UUID gradingPlan(JdbcTemplate jdbc, String challenge) {
        UUID version = UUID.randomUUID();
        jdbc.update("INSERT INTO grading_plan_versions "
                + "(plan_version_id,challenge_id,version,document_content,content_hash,adapter_policy_version,created_by,created_at) "
                + "VALUES (?,?,1,'{}',?,'test-policy','teacher',now())", version, challenge, "a".repeat(64));
        return version;
    }

    private static String challenge(JdbcTemplate jdbc) {
        String language = UUID.randomUUID().toString();
        String profile = UUID.randomUUID().toString();
        String type = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO languages (language_id,name) VALUES (?, ?)", language, language.substring(0, 20));
        jdbc.update("INSERT INTO profiles (profile_id,name,language_id,version,is_active) VALUES (?, 'test', ?, 1, true)",
                profile, language);
        jdbc.update("INSERT INTO challenge_types (challenge_type_id,profile_id,modification_datetime,version,"
                + "is_active,allow_multifile) VALUES (?, ?, now(), 1, true, false)", type, profile);
        boolean scoped = hasOrganization(jdbc, "practical_challenges");
        jdbc.update("INSERT INTO practical_challenges (practical_challenge_id,challenge_type_id,statement,"
                + "repository_url,version_commit_sha,creation_datetime,version"
                + (scoped ? ",organization_id" : "") + ") "
                + "VALUES (?, ?, 'test', 'https://example.invalid', 'sha', now(), 1"
                + (scoped ? ",'" + TEST_ORGANIZATION + "'" : "") + ")", challenge, type);
        return challenge;
    }

    private static String attempt(JdbcTemplate jdbc, String challenge) {
        String attempt = UUID.randomUUID().toString();
        if (hasOrganization(jdbc, "attempts")) {
            jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime, "
                    + "organization_id) SELECT ?, practical_challenge_id, 'https://example.invalid/attempt', now(), "
                    + "organization_id FROM practical_challenges WHERE practical_challenge_id = ?", attempt, challenge);
        } else {
            jdbc.update("INSERT INTO attempts (attempt_id, practical_challenge_id, repository_url, creation_datetime) "
                    + "VALUES (?, ?, 'https://example.invalid/attempt', now())", attempt, challenge);
        }
        return attempt;
    }

    private static boolean hasOrganization(JdbcTemplate jdbc, String table) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM information_schema.columns "
                + "WHERE table_schema = current_schema() AND table_name = ? AND column_name = 'organization_id')",
                Boolean.class, table));
    }

    private static UUID correction(JdbcTemplate jdbc, String attempt, String status, String quality,
            boolean evidenceOnly, String createdAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO engine_corrections (engine_correction_id, attempt_id, evaluation_profile_id, status, "
                + "quality, evidence_only, creation_datetime) SELECT ?, ?, evaluation_profile_id, ?, ?, ?, "
                + "CAST(? AS timestamptz) FROM evaluation_profiles LIMIT 1", id, attempt, status,
                quality == null ? null : new BigDecimal(quality), evidenceOnly, createdAt);
        return id;
    }

    @Test
    void anExistingV74UpgradeAddsAuthoringWithoutChangingHistoryOrData() {
        JdbcTemplate jdbc = database("upgrade_v74_authoring");
        Flyway baseline = flyway(jdbc, "upgrade_v74_authoring", "74");
        assertThat(baseline.migrate().migrationsExecuted).isPositive();
        baseline.validate();
        jdbc.update("INSERT INTO attempt_review_marks (mark_id, attempt_id, motive, severity, state, rationale, "
                + "created_by, created_at, updated_at) VALUES (gen_random_uuid(), 'v74-attempt', 'OTHER', "
                + "'OBSERVATION', 'OPEN', 'Preserve this V74 review', 'teacher', now(), now())");
        List<Map<String, Object>> beforeHistory = history(jdbc);
        List<Map<String, Object>> beforeProfiles = profiles(jdbc);

        Flyway upgrade = flyway(jdbc, "upgrade_v74_authoring", "75");
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(1);
        upgrade.validate();

        assertThat(upgrade.info().current().getVersion().getVersion()).isEqualTo("75");
        assertThat(jdbc.queryForObject("SELECT rationale FROM attempt_review_marks WHERE attempt_id = 'v74-attempt'",
                String.class)).isEqualTo("Preserve this V74 review");
        assertThat(profiles(jdbc)).isEqualTo(beforeProfiles);
        List<Map<String, Object>> afterHistory = history(jdbc);
        assertThat(afterHistory).hasSize(beforeHistory.size() + 1);
        assertThat(afterHistory.subList(0, beforeHistory.size())).isEqualTo(beforeHistory);
        assertThat(afterHistory.get(afterHistory.size() - 1))
                .containsEntry("version", "75")
                .containsEntry("script", "V75__authoring_copilot_operations.sql")
                .containsEntry("success", true);
        assertThat(jdbc.queryForObject("SELECT to_regclass('authoring_operations') IS NOT NULL", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT to_regclass('authoring_proposals') IS NOT NULL", Boolean.class))
                .isTrue();
    }

    @Test
    void anExistingTypeScriptV55UpgradesNormallyWithoutChangingItsHistoryOrData() {
        JdbcTemplate jdbc = database("upgrade_v55");
        flyway(jdbc, "upgrade_v55", "55").migrate();
        List<Map<String, Object>> beforeHistory = history(jdbc);
        List<Map<String, Object>> beforeProfiles = profiles(jdbc);

        Flyway upgrade = flyway(jdbc, "upgrade_v55", "57");
        assertThat(upgrade.migrate().migrationsExecuted).isEqualTo(2);
        upgrade.validate();

        assertThat(history(jdbc)).containsAll(beforeHistory);
        assertThat(profiles(jdbc)).containsAll(beforeProfiles);
        assertFinalOrder(jdbc);
    }

    @Test
    void historicalReviewMarksV55AndJavaScriptV56KeepTheirRecordsAndChecksums() throws Exception {
        JdbcTemplate jdbc = historicalDatabase("legacy_marks", true);
        List<Map<String, Object>> before = profiles(jdbc);
        List<Integer> checksums = jdbc.queryForList("SELECT checksum FROM flyway_schema_history "
                + "WHERE version IN ('55', '56') ORDER BY version", Integer.class);
        jdbc.update("INSERT INTO attempt_review_marks (mark_id, attempt_id, motive, severity, state, rationale, "
                + "created_by, created_at, updated_at) VALUES (gen_random_uuid(), 'legacy-attempt', 'OTHER', "
                + "'OBSERVATION', 'OPEN', 'Preserve this review', 'teacher', now(), now())");

        relocate(jdbc, "V56__javascript_rubric_preset.sql", "57", "V57__javascript_rubric_preset.sql");
        relocate(jdbc, "V55__attempt_review_marks.sql", "56", "V56__attempt_review_marks.sql");
        reconcile(jdbc, "legacy_marks", "55");

        assertThat(profiles(jdbc)).containsAll(before);
        assertThat(jdbc.queryForObject("SELECT rationale FROM attempt_review_marks", String.class))
                .isEqualTo("Preserve this review");
        assertThat(jdbc.queryForList("SELECT checksum FROM flyway_schema_history "
                + "WHERE version IN ('56', '57') ORDER BY version", Integer.class)).isEqualTo(checksums);
    }

    @Test
    void historicalTypeScriptV55AndJavaScriptV56OnlyNeedTheMissingReviewMigration() throws Exception {
        JdbcTemplate jdbc = historicalDatabase("legacy_node", false);
        List<Map<String, Object>> before = profiles(jdbc);
        Integer checksum = jdbc.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version = '56'",
                Integer.class);

        relocate(jdbc, "V56__javascript_rubric_preset.sql", "57", "V57__javascript_rubric_preset.sql");
        reconcile(jdbc, "legacy_node", "56");

        assertThat(profiles(jdbc)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version = '57'",
                Integer.class)).isEqualTo(checksum);
    }

    private JdbcTemplate historicalDatabase(String schema, boolean reviewMarks) throws Exception {
        try (var scripts = Files.list(Path.of("src/main/resources/db/migration"))) {
            for (Path script : scripts.toList()) {
                String name = script.getFileName().toString();
                String excluded = reviewMarks ? "V55__typescript_rubric_preset.sql" : "V56__attempt_review_marks.sql";
                if (!name.equals(excluded)) {
                    String historicalName = name.replace("V57__javascript", "V56__javascript");
                    if (reviewMarks) {
                        historicalName = historicalName.replace("V56__attempt_review", "V55__attempt_review");
                    }
                    Files.copy(script, historicalScripts.resolve(historicalName));
                }
            }
        }
        JdbcTemplate jdbc = database(schema);
        Flyway.configure().dataSource(jdbc.getDataSource()).schemas(schema)
                .locations("filesystem:" + historicalScripts.toAbsolutePath()).load().migrate();
        return jdbc;
    }

    private void relocate(JdbcTemplate jdbc, String oldScript, String version, String newScript) {
        assertThat(jdbc.update("UPDATE flyway_schema_history SET version = ?, script = ? "
                + "WHERE script = ? AND success", version, newScript, oldScript)).isEqualTo(1);
    }

    private void reconcile(JdbcTemplate jdbc, String schema, String pending) {
        assertThatThrownBy(() -> flyway(jdbc, schema, "latest").validate())
                .hasMessageContaining("Detected resolved migration not applied to database: " + pending);
        Flyway repairMigration = Flyway.configure().dataSource(jdbc.getDataSource()).schemas(schema)
                .locations("classpath:db/migration").outOfOrder(true).target("57").load();
        assertThat(repairMigration.migrate().migrationsExecuted).isEqualTo(1);
        Flyway strict = flyway(jdbc, schema, "latest");
        strict.validate();
        assertThat(strict.info().pending()).isEmpty();
        assertFinalOrder(jdbc);
    }

    private void assertFinalOrder(JdbcTemplate jdbc) {
        assertThat(jdbc.queryForList("SELECT script FROM flyway_schema_history "
                + "WHERE version IN ('55', '56', '57') ORDER BY version", String.class)).containsExactly(
                        "V55__typescript_rubric_preset.sql", "V56__attempt_review_marks.sql",
                        "V57__javascript_rubric_preset.sql");
    }

    private List<Map<String, Object>> history(JdbcTemplate jdbc) {
        return jdbc.queryForList("SELECT installed_rank, version, description, script, checksum, success "
                + "FROM flyway_schema_history WHERE success ORDER BY installed_rank");
    }

    private List<Map<String, Object>> profiles(JdbcTemplate jdbc) {
        return jdbc.queryForList("SELECT p.*, w.dimension, w.weight FROM evaluation_profiles p "
                + "JOIN profile_dimension_weights w ON p.evaluation_profile_id = w.evaluation_profile_id "
                + "ORDER BY p.name, w.dimension");
    }
}
