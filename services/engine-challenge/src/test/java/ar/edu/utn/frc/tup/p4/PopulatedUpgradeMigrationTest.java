package ar.edu.utn.frc.tup.p4;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.attempts.worker.PracticalProvisioningWorker;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * I024 populated pre-upgrade fixture: a PostgreSQL database is populated at V19 with
 * historical rows, advanced to V43, and seeded with time-limit cases before application
 * startup applies V44. Historical rows must survive, the new data migration must preserve
 * practical and explicit settings, and shared mappings must still read them.
 * Runtime continuation over those rows is covered by the P8 continuation scenarios.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
    "spring.jpa.hibernate.ddl-auto=none",
    "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
    "spring.jpa.show-sql=false",
    "spring.flyway.enabled=true",
    "spring.flyway.target=77",
    "spring.kafka.listener.auto-startup=false",
    "app.practical-challenge.reconciliation.enabled=false",
    "app.theoretical-challenge.reconciliation.enabled=false",
    "eureka.client.enabled=false"
})
@MockitoBean(types = {JwksRefreshJob.class, PracticalProvisioningWorker.class})
class PopulatedUpgradeMigrationTest {
    private static final String PRE_UPGRADE_VERSION = "19";
    private static final String POPULATED_DATA_VERSION = "77";
    private static final UUID AUTHOR = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID STUDENT = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-0000000000a3");
    private static final UUID PRACTICAL_WITH_RECEIPT = UUID.fromString("11111111-0000-0000-0000-000000000001");
    private static final UUID PRACTICAL_PLAIN = UUID.fromString("11111111-0000-0000-0000-000000000002");
    private static final UUID THEORETICAL = UUID.fromString("11111111-0000-0000-0000-000000000003");
    private static final UUID PRACTICAL_WITH_RECEIPT_VERSION = UUID.fromString("22222222-0000-0000-0000-000000000001");
    private static final UUID PRACTICAL_PLAIN_VERSION = UUID.fromString("22222222-0000-0000-0000-000000000002");
    private static final UUID THEORETICAL_VERSION = UUID.fromString("22222222-0000-0000-0000-000000000003");
    private static final UUID STARTED_ATTEMPT = UUID.fromString("33333333-0000-0000-0000-000000000001");
    private static final UUID REVIEW_ATTEMPT = UUID.fromString("33333333-0000-0000-0000-000000000002");
    private static final UUID PROVISIONING_ATTEMPT = UUID.fromString("33333333-0000-0000-0000-000000000003");
    private static final UUID COMPLETED_ATTEMPT = UUID.fromString("33333333-0000-0000-0000-000000000004");
    private static final UUID FAILED_ATTEMPT = UUID.fromString("33333333-0000-0000-0000-000000000005");
    private static final UUID RESULT = UUID.fromString("44444444-0000-0000-0000-000000000001");
    private static final UUID PROGRESS = UUID.fromString("44444444-0000-0000-0000-000000000002");
    private static final UUID OUTBOX_EVENT = UUID.fromString("44444444-0000-0000-0000-000000000003");
    private static final UUID RECEIPT_EVENT = UUID.fromString("44444444-0000-0000-0000-000000000004");
    private static final LocalDateTime OPENED_AT = LocalDateTime.of(2026, 3, 1, 10, 0);
    private static final String LEGACY_SNAPSHOT = "{\"PAR-01\":2,\"xpByDifficulty\":{\"medium\":250}}";
    private static final String LEGACY_RESOLUTION_FINGERPRINT = "7c73e7304a117d6d3a2419d559f293929866a8c8d5d9d76887e02410aabad8a5";

    private static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(PopulatedUpgradeMigrationTest.class);

    static {
        migrateTo(PRE_UPGRADE_VERSION);
        insertHistoricalRows();
        migrateTo("43");
        seedTimeLimitDefaultCases();
        migrateTo("54");
        seedUnconfirmedTimeoutSubmission();
        migrateTo("75");
        seedLegacyCorrectionReceipts();
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
    }

    @Test
    void migratesPopulatedDataThroughTheLastPreOrganizationVersion(@Autowired Flyway flyway,
            @Autowired JdbcTemplate jdbc) {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo(POPULATED_DATA_VERSION);
        assertThat(columnExists(jdbc, "attempt", "organization_id")).isFalse();

        assertThat(columnExists(jdbc, "attempt", "node_id")).isTrue();
        assertThat(columnExists(jdbc, "attempt", "effective_retries")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt WHERE effective_retries IS NULL", Integer.class))
                .as("V69 leaves legacy retry allowances unfrozen rather than inferring a cohort policy")
                .isEqualTo(5);
        assertThat(columnExists(jdbc, "attempt", "practical_review_reason")).isTrue();
        assertThat(columnExists(jdbc, "attempt", "correction_id")).isTrue();
        assertThat(columnExists(jdbc, "attempt", "required_minimums_met")).isTrue();
        assertThat(columnExists(jdbc, "practical_attempt_event_receipt", "required_minimums_met")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt WHERE required_minimums_met IS NOT NULL",
                Integer.class)).as("V76 never invents a minimum check for historical attempts").isZero();
        assertThat(columnExists(jdbc, "attempt", "node_exam_mode")).isTrue();
        assertThat(columnExists(jdbc, "practical_attempt_event_receipt", "correction_id")).isTrue();
        assertThat(columnExists(jdbc, "outbox_event", "message_key")).isTrue();
        assertThat(columnExists(jdbc, "attempt", "practical_content_id")).isFalse();
        assertThat(columnExists(jdbc, "practical_content_receipt", "content_id")).isFalse();
        assertThat(tableExists(jdbc, "practical_attempt_event_receipt")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM practical_attempt_event_receipt", Integer.class))
                .isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM practical_attempt_event_receipt "
                + "WHERE required_minimums_met IS NOT NULL", Integer.class)).isZero();
        assertThat(columnExists(jdbc, "attempt", "expires_at")).isTrue();
        assertThat(columnExists(jdbc, "attempt", "finalization_pending")).isTrue();
        assertThat(columnExists(jdbc, "attempt", "counts_toward_budget")).isTrue();
        assertThat(columnExists(jdbc, "attempt", "provisioning_requested_at")).isTrue();
        assertThat(columnExists(jdbc, "attempt", "reservation_confirmed_at")).isTrue();
        assertThat(columnExists(jdbc, "attempt", "workspace_deadline")).isTrue();
        assertThat(columnExists(jdbc, "outbox_event", "publish_at")).isTrue();
        assertThat(columnExists(jdbc, "challenge_version", "due_date")).isTrue();
        assertThat(columnExists(jdbc, "challenge", "opens_at")).isTrue();
        assertThat(columnExists(jdbc, "challenge", "opening_retry_at")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge WHERE opens_at IS NOT NULL", Integer.class))
                .isZero();
        assertThat(columnExists(jdbc, "attempt", "life_hold_id")).isTrue();
        assertThat(tableExists(jdbc, "attempt_liquidation_rejection")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_liquidation_rejection", Integer.class))
                .isZero();
        assertThat(tableExists(jdbc, "attempt_liquidation_confirmation")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_liquidation_confirmation", Integer.class))
                .isZero();
        assertThat(columnExists(jdbc, "attempt", "item_effects")).isTrue();
        for (String setting : List.of("late_policy", "time_limit_minutes", "grading_mode", "max_score",
                "on_time_limit", "xp", "xp_multiplier", "allowed_item_effects", "results_visibility")) {
            assertThat(columnExists(jdbc, "challenge_version", setting)).as(setting).isTrue();
        }
        assertThat(columnExists(jdbc, "challenge_version", "xp_semantics"))
                .as("V65 stores how each version interprets its configured xp").isTrue();
        for (String deprecated : List.of("opens_at", "closes_at", "recovery_allowed",
                "life_at_stake_policy", "visible_before_open")) {
            assertThat(columnExists(jdbc, "challenge_version", deprecated)).as(deprecated).isFalse();
        }
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM challenge_version WHERE xp IS NOT NULL", Integer.class))
                .as("V58 adds xp without backfilling historical versions").isZero();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM challenge_version WHERE xp_semantics IS NOT NULL", Integer.class))
                .as("V65 leaves historical xp_semantics NULL; the engine reads them as FLAT").isZero();
        // Historical versions keep NULL settings, which the engine reads as the previous behavior (G09-HU37).
        assertThat(jdbc.queryForObject("SELECT count(*) FROM challenge_version WHERE grading_mode IS NOT NULL",
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT character_maximum_length FROM information_schema.columns "
                + "WHERE table_name = 'challenge_version' AND column_name = 'changed_fields'", Integer.class))
                .isEqualTo(1000);
        assertThat(tableExists(jdbc, "challenge_course_assignment")).isFalse();
        assertThat(tableExists(jdbc, "rectification_recovery_state")).isFalse();
        assertThat(tableExists(jdbc, "rectification_recovery_retry")).isFalse();
        assertThat(columnExists(jdbc, "challenge", "scheduled_publication_at")).isFalse();
        assertThat(tableExists(jdbc, "attempt_ai_evaluation")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_ai_evaluation", Integer.class))
                .isZero();
        assertThat(columnExists(jdbc, "attempt", "ai_evaluation_pending")).isTrue();
        assertThat(columnExists(jdbc, "attempt", "correction_complexity")).isTrue();
        assertThat(columnExists(jdbc, "attempt", "correction_ai_usage_score")).isTrue();
        assertThat(tableExists(jdbc, "attempt_grade_revision")).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_grade_revision", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt WHERE correction_ai_usage_score IS NOT NULL",
                Integer.class)).isZero();
    }

    @Test
    void minimumMigrationPreservesLegacyReceiptsAndRejectsUngradedConstraints(@Autowired JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject("SELECT quality FROM practical_attempt_event_receipt WHERE event_id = ?",
                BigDecimal.class, RECEIPT_EVENT)).isEqualByComparingTo("94.90");
        assertThat(jdbc.queryForObject("SELECT processed FROM practical_attempt_event_receipt WHERE event_id = ?",
                Boolean.class, RECEIPT_EVENT)).isFalse();
        String update = "UPDATE practical_attempt_event_receipt SET required_minimums_met = ? WHERE event_id = ?";
        try {
            assertThat(jdbc.update(update, false, RECEIPT_EVENT)).isOne();
            assertThat(jdbc.update(update, true, RECEIPT_EVENT)).isOne();
            assertThatThrownBy(() -> jdbc.update("UPDATE practical_attempt_event_receipt "
                    + "SET correction_status = NULL WHERE event_id = ?", RECEIPT_EVENT))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(() -> jdbc.update(update, false, OUTBOX_EVENT))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbc.update(update, null, RECEIPT_EVENT);
        }
    }

    private static void seedLegacyCorrectionReceipts() {
        try (Connection connection = DriverManager.getConnection(
                DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword());
                PreparedStatement insert = connection.prepareStatement("INSERT INTO practical_attempt_event_receipt "
                        + "(event_id, attempt_id, event_type, processed, correction_status, quality) VALUES "
                        + "(?, ?, 'CHALLENGE_CORRECTED', false, 'COMPLETED', 94.90), "
                        + "(?, ?, 'ATTEMPT_FINALIZED', true, NULL, NULL)")) {
            insert.setObject(1, RECEIPT_EVENT);
            insert.setObject(2, STARTED_ATTEMPT);
            insert.setObject(3, OUTBOX_EVENT);
            insert.setObject(4, COMPLETED_ATTEMPT);
            insert.executeUpdate();
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot seed pre-minimum legacy receipts", failure);
        }
    }

    @Test
    void keepsHistoricalRowsAndAppliesTheDataMigrations(@Autowired JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM attempt WHERE student_id = ?", Integer.class, STUDENT)).isEqualTo(5);
        assertThat(jdbc.queryForObject(
                "SELECT status FROM attempt WHERE id = ?", String.class, STARTED_ATTEMPT))
                .isEqualTo("STARTED");
        assertThat(jdbc.queryForObject(
                "SELECT status FROM attempt WHERE id = ?", String.class, REVIEW_ATTEMPT))
                .as("V22 returns ungraded practical attempts to SUBMITTED")
                .isEqualTo("SUBMITTED");
        assertThat(jdbc.queryForObject(
                "SELECT started_at FROM attempt WHERE id = ?", Timestamp.class, PROVISIONING_ATTEMPT))
                .as("V19 allows an unstarted provisioning attempt")
                .isNull();
        assertThat(jdbc.queryForObject(
                "SELECT resolution_duration_seconds FROM attempt WHERE id = ?", Long.class, COMPLETED_ATTEMPT))
                .isEqualTo(600L);
        assertThat(jdbc.queryForObject(
                "SELECT closure_reason FROM attempt WHERE id = ?", String.class, FAILED_ATTEMPT))
                .isEqualTo("EXPIRED");
        assertThat(jdbc.queryForList(
                "SELECT node_id FROM attempt WHERE student_id = ?", UUID.class, STUDENT))
                .as("V24 leaves historical node ids null")
                .containsOnlyNulls();
        assertThat(jdbc.queryForList(
                "SELECT practical_review_reason FROM attempt WHERE student_id = ?", String.class, STUDENT))
                .containsOnlyNulls();

        assertThat(jdbc.queryForObject(
                "SELECT content_reference FROM challenge_version WHERE id = ?", String.class,
                PRACTICAL_WITH_RECEIPT_VERSION))
                .as("V23 pins the received template to the challenge and drops the Git reference")
                .isEqualTo(PRACTICAL_WITH_RECEIPT.toString());
        assertThat(jdbc.queryForObject(
                "SELECT content_reference FROM challenge_version WHERE id = ?", String.class,
                PRACTICAL_PLAIN_VERSION))
                .isNull();
        assertThat(jdbc.queryForObject(
                "SELECT content_reference FROM challenge_version WHERE id = ?", String.class, THEORETICAL_VERSION))
                .isEqualTo("theory-reference");
        assertThat(jdbc.queryForObject(
                "SELECT on_time_limit FROM challenge_version WHERE id = ?", String.class, THEORETICAL_VERSION))
                .as("V44 assigns SUBMIT to existing theoretical time limits without an explicit action")
                .isEqualTo("SUBMIT");
        assertThat(jdbc.queryForObject(
                "SELECT on_time_limit FROM challenge_version WHERE id = ?", String.class, PRACTICAL_PLAIN_VERSION))
                .as("V44 leaves practical time-limit defaults unchanged")
                .isNull();
        assertThat(jdbc.queryForObject(
                "SELECT on_time_limit FROM challenge_version WHERE id = ?", String.class, PRACTICAL_WITH_RECEIPT_VERSION))
                .as("V44 preserves an explicitly configured action")
                .isEqualTo("CLOSE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt WHERE correction_id IS NOT NULL", Integer.class))
                .as("V45 never deduces the correction of a historical attempt")
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt", Integer.class))
                .as("V45 keeps every historical attempt")
                .isPositive();

        assertThat(jdbc.queryForObject(
                "SELECT message_key FROM outbox_event WHERE id = ?", String.class, OUTBOX_EVENT)).isNull();
        assertThat(jdbc.queryForObject(
                "SELECT attempt_count FROM outbox_event WHERE id = ?", Integer.class, OUTBOX_EVENT)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT attempts_used FROM challenge_progress WHERE id = ?", Integer.class, PROGRESS)).isEqualTo(2);
        assertThat(jdbc.queryForObject(
                "SELECT score FROM attempt_result WHERE id = ?", BigDecimal.class, RESULT))
                .isEqualByComparingTo("85.00");

    }

    private static void migrateTo(String version) {
        Flyway.configure()
                .dataSource(DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion(version))
                .load()
                .migrate();
    }

    private static void insertHistoricalRows() {
        try (Connection connection = DriverManager.getConnection(
                DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())) {
            Timestamp openedAt = Timestamp.valueOf(OPENED_AT);
            insertChallenge(connection, PRACTICAL_WITH_RECEIPT, "PRACTICAL");
            insertChallenge(connection, PRACTICAL_PLAIN, "PRACTICAL");
            insertChallenge(connection, THEORETICAL, "THEORETICAL");
            insertVersion(connection, PRACTICAL_WITH_RECEIPT_VERSION, PRACTICAL_WITH_RECEIPT, "legacy-git-sha");
            insertVersion(connection, PRACTICAL_PLAIN_VERSION, PRACTICAL_PLAIN, "legacy-git-sha-2");
            insertVersion(connection, THEORETICAL_VERSION, THEORETICAL, "theory-reference");
            insertStatement(connection,
                    "INSERT INTO practical_content_receipt (challenge_id, event_id, content_id, received_at)"
                            + " VALUES (?, ?, ?, ?)",
                    statement -> {
                        statement.setObject(1, PRACTICAL_WITH_RECEIPT);
                        statement.setObject(2, RECEIPT_EVENT);
                        statement.setString(3, "legacy-content");
                        statement.setTimestamp(4, openedAt);
                    });

            insertAttempt(connection, STARTED_ATTEMPT, "STARTED", 1, openedAt, null, null, null);
            insertAttempt(connection, REVIEW_ATTEMPT, "REVIEW_REQUIRED", 2, openedAt, at(30), null, null);
            insertAttempt(connection, PROVISIONING_ATTEMPT, "PROVISIONING", 3, null, null, null, null);
            insertAttempt(connection, COMPLETED_ATTEMPT, "COMPLETED", 4, openedAt, at(10), at(20), null);
            insertAttempt(connection, FAILED_ATTEMPT, "FAILED", 5, openedAt, at(20), at(40), "EXPIRED");
            insertStatement(connection,
                    "UPDATE attempt SET active_attempt_key = ?, reward_parameters_snapshot = ?,"
                            + " is_mandatory = TRUE WHERE id = ?",
                    statement -> {
                        statement.setString(1, "legacy-active-key-1");
                        statement.setString(2, LEGACY_SNAPSHOT);
                        statement.setObject(3, STARTED_ATTEMPT);
                    });
            insertStatement(connection,
                    "UPDATE attempt SET coins = ?, experience = ?, used_items = ?,"
                            + " resolution_duration_seconds = ?, resolution_fingerprint = ?,"
                            + " correction_dispatched_at = ?, practical_content_id = ?"
                            + " WHERE id = ?",
                    statement -> {
                        statement.setBigDecimal(1, new BigDecimal("12.50"));
                        statement.setInt(2, 777);
                        statement.setString(3, "item-1,item-2");
                        statement.setLong(4, 600L);
                        statement.setString(5, LEGACY_RESOLUTION_FINGERPRINT);
                        statement.setTimestamp(6, at(21));
                        statement.setString(7, "legacy-git-sha");
                        statement.setObject(8, COMPLETED_ATTEMPT);
                    });
            insertStatement(connection,
                    "UPDATE attempt SET correction_idempotency_key = ? WHERE id = ?",
                    statement -> {
                        statement.setObject(1, UUID.fromString("55555555-0000-0000-0000-000000000002"));
                        statement.setObject(2, STARTED_ATTEMPT);
                    });
            insertStatement(connection,
                    "UPDATE attempt SET correction_idempotency_key = ? WHERE id = ?",
                    statement -> {
                        statement.setObject(1, UUID.fromString("55555555-0000-0000-0000-000000000003"));
                        statement.setObject(2, REVIEW_ATTEMPT);
                    });

            insertStatement(connection,
                    "INSERT INTO attempt_result (id, attempt_id, status, score, evaluation_reference,"
                            + " idempotency_key, evaluated_at, created_by, created_at)"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    statement -> {
                        statement.setObject(1, RESULT);
                        statement.setObject(2, COMPLETED_ATTEMPT);
                        statement.setString(3, "PASSED");
                        statement.setBigDecimal(4, new BigDecimal("85.00"));
                        statement.setString(5, "legacy-evaluation");
                        statement.setString(6, "legacy-result-key");
                        statement.setTimestamp(7, at(22));
                        statement.setObject(8, AUTHOR);
                        statement.setTimestamp(9, at(22));
                    });
            insertStatement(connection,
                    "INSERT INTO challenge_progress (id, student_id, challenge_id, course_id, status,"
                            + " attempts_used, attempts_left, created_by, created_at)"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    statement -> {
                        statement.setObject(1, PROGRESS);
                        statement.setObject(2, STUDENT);
                        statement.setObject(3, PRACTICAL_WITH_RECEIPT);
                        statement.setObject(4, COURSE);
                        statement.setString(5, "IN_PROGRESS");
                        statement.setInt(6, 2);
                        statement.setInt(7, 1);
                        statement.setObject(8, AUTHOR);
                        statement.setTimestamp(9, openedAt);
                    });
            insertStatement(connection,
                    "INSERT INTO outbox_event (id, aggregate_type, aggregate_id, event_type, payload, status,"
                            + " created_by, created_at, attempt_count)"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    statement -> {
                        statement.setObject(1, OUTBOX_EVENT);
                        statement.setString(2, "ATTEMPT");
                        statement.setObject(3, COMPLETED_ATTEMPT);
                        statement.setString(4, "CHALLENGE_COMPLETED");
                        statement.setString(5, "{\"nota\":85.0,\"clave_idempotencia\":\"legacy-result-key\"}");
                        statement.setString(6, "PENDING");
                        statement.setObject(7, AUTHOR);
                        statement.setTimestamp(8, at(22));
                        statement.setInt(9, 0);
                    });
        } catch (Exception failure) {
            throw new IllegalStateException("Could not populate the pre-upgrade fixture", failure);
        }
    }

    private static void seedUnconfirmedTimeoutSubmission() {
        try (Connection connection = DriverManager.getConnection(
                DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())) {
            insertStatement(connection,
                    "UPDATE attempt SET expires_at = submitted_at, is_late = TRUE WHERE id = ?",
                    statement -> statement.setObject(1, REVIEW_ATTEMPT));
        } catch (Exception failure) {
            throw new IllegalStateException("Could not seed the timeout submission", failure);
        }
    }

    private static void seedTimeLimitDefaultCases() {
        try (Connection connection = DriverManager.getConnection(
                DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())) {
            insertStatement(connection,
                    "UPDATE challenge_version SET time_limit_minutes = 30 WHERE id IN (?, ?, ?)",
                    statement -> {
                        statement.setObject(1, THEORETICAL_VERSION);
                        statement.setObject(2, PRACTICAL_PLAIN_VERSION);
                        statement.setObject(3, PRACTICAL_WITH_RECEIPT_VERSION);
                    });
            insertStatement(connection,
                    "UPDATE challenge_version SET on_time_limit = 'CLOSE' WHERE id = ?",
                    statement -> statement.setObject(1, PRACTICAL_WITH_RECEIPT_VERSION));
        } catch (Exception failure) {
            throw new IllegalStateException("Could not seed time-limit default cases", failure);
        }
    }

    private static Timestamp at(int minutesFromOpening) {
        return Timestamp.valueOf(OPENED_AT.plusMinutes(minutesFromOpening));
    }

    private static void insertChallenge(Connection connection, UUID id, String type) throws Exception {
        insertStatement(connection,
                "INSERT INTO challenge (id, author_id, type, status, current_version, created_by, created_at)"
                        + " VALUES (?, ?, ?, 'PUBLISHED', 1, ?, ?)",
                statement -> {
                    statement.setObject(1, id);
                    statement.setObject(2, AUTHOR);
                    statement.setString(3, type);
                    statement.setObject(4, AUTHOR);
                    statement.setTimestamp(5, Timestamp.valueOf(OPENED_AT.minusDays(1)));
                });
    }

    private static void insertVersion(
            Connection connection, UUID id, UUID challengeId, String contentReference) throws Exception {
        insertStatement(connection,
                "INSERT INTO challenge_version (id, challenge_id, version_number, title, difficulty,"
                        + " content_reference, created_by, created_at, retries, approval_threshold, mandatory)"
                        + " VALUES (?, ?, 1, ?, 'MEDIUM', ?, ?, ?, 2, 60, TRUE)",
                statement -> {
                    statement.setObject(1, id);
                    statement.setObject(2, challengeId);
                    statement.setString(3, "Historical version");
                    statement.setString(4, contentReference);
                    statement.setObject(5, AUTHOR);
                    statement.setTimestamp(6, Timestamp.valueOf(OPENED_AT.minusDays(1)));
                });
    }

    private static void insertAttempt(
            Connection connection,
            UUID id,
            String status,
            int attemptNumber,
            Timestamp startedAt,
            Timestamp submittedAt,
            Timestamp completedAt,
            String closureReason) throws Exception {
        insertStatement(connection,
                "INSERT INTO attempt (id, student_id, challenge_id, challenge_version_id, course_id,"
                        + " attempt_number, status, started_at, submitted_at, completed_at, created_by, created_at,"
                        + " closure_reason, category, correction_idempotency_key)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'NORMAL', ?)",
                statement -> {
                    statement.setObject(1, id);
                    statement.setObject(2, STUDENT);
                    statement.setObject(3, PRACTICAL_WITH_RECEIPT);
                    statement.setObject(4, PRACTICAL_WITH_RECEIPT_VERSION);
                    statement.setObject(5, COURSE);
                    statement.setInt(6, attemptNumber);
                    statement.setString(7, status);
                    statement.setTimestamp(8, startedAt);
                    statement.setTimestamp(9, submittedAt);
                    statement.setTimestamp(10, completedAt);
                    statement.setObject(11, STUDENT);
                    statement.setTimestamp(12, startedAt == null
                            ? Timestamp.valueOf(OPENED_AT.minusMinutes(1)) : startedAt);
                    statement.setString(13, closureReason);
                    statement.setObject(14, UUID.randomUUID());
                });
    }

    private static void insertStatement(
            Connection connection, String sql, StatementBinder binder) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            statement.executeUpdate();
        }
    }

    private static boolean columnExists(JdbcTemplate jdbc, String tableName, String columnName) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.columns"
                        + " WHERE table_schema = 'public' AND table_name = ? AND column_name = ?",
                Integer.class, tableName, columnName);
        return count != null && count > 0;
    }

    private static boolean tableExists(JdbcTemplate jdbc, String tableName) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables"
                        + " WHERE table_schema = 'public' AND table_name = ?",
                Integer.class, tableName);
        return count != null && count > 0;
    }

    @FunctionalInterface
    private interface StatementBinder {
        void bind(PreparedStatement statement) throws Exception;
    }
}
