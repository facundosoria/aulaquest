package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import jakarta.persistence.Column;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Contract of the real Flyway scripts {@code V13}, {@code V15}, {@code V21},
 * {@code V24} and {@code V32}. The other tests build the schema from the entities, so nothing else
 * would notice a migration that drifts from them or loses a constraint. The
 * scripts are run as they are on H2 in PostgreSQL mode (not a PostgreSQL run,
 * which would need Docker) and their constraints are exercised.
 */
class SessionSchemaContractTest {

    private static final String INSERT = "insert into assessment_sessions (session_id, attempt_id, student_id, "
            + "active_attempt_id, state, liveness, device_key_id, device_public_key, install_id, app_version, os, "
            + "token_expires_at, scopes, created_at, version, total_deadline_at) "
            + "values (?, ?, 'student', ?, 'ACTIVE', 'ONLINE', 'key', 'pub', ?, '1.0', 'os', ?, 'AI', ?, 0, ?)";

    private JdbcTemplate jdbc;

    @BeforeEach
    void migrate() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:sessions-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(dataSource);
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V13__assessment_sessions.sql"),
                new ClassPathResource("db/migration/V15__assessment_consent_contract.sql"),
                new ClassPathResource("db/migration/V24__assessment_session_stack_snapshot.sql"))
                .execute(dataSource);
        jdbc.execute("create table attempts (attempt_id varchar(36) primary key)");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V21__attempt_author_identity.sql"))
                .execute(dataSource);
        new ResourceDatabasePopulator(new ClassPathResource(
                "db/migration/V32__remove_local_assessment_token_hashes.sql")).execute(dataSource);
        new ResourceDatabasePopulator(new ClassPathResource(
                "db/migration/V174__assessment_session_desktop_ready.sql")).execute(dataSource);
        new ResourceDatabasePopulator(new ClassPathResource(
                "db/migration/V229__deadline_upload_claims.sql")).execute(dataSource);
    }

    @AfterEach
    void drop() {
        jdbc.execute("drop all objects");
    }

    private void insert(String attemptId, String activeAttemptId) {
        Timestamp now = Timestamp.from(Instant.parse("2026-10-03T12:00:00Z"));
        jdbc.update(INSERT, UUID.randomUUID(), attemptId, activeAttemptId, UUID.randomUUID(), now, now, now);
    }

    private long count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }

    @Test
    void anAttemptCannotHaveTwoActiveSessions() {
        insert("attempt-1", "attempt-1");

        assertThatThrownBy(() -> insert("attempt-1", "attempt-1"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void manySessionsCanBeNoLongerActiveForTheSameAttempt() {
        insert("attempt-1", null);
        insert("attempt-1", null);
        insert("attempt-1", "attempt-1");

        assertThat(count("assessment_sessions")).isEqualTo(3);
    }

    @Test
    void theAttemptIsAPlainColumnWithoutAForeignKey() {
        insert("an-attempt-that-does-not-exist", null);

        Long foreignKeys = jdbc.queryForObject("select count(*) from information_schema.table_constraints "
                + "where lower(table_name) in ('assessment_sessions', 'assessment_consents') "
                + "and constraint_type = 'FOREIGN KEY'", Long.class);
        assertThat(foreignKeys).isZero();
    }

    @Test
    void aSessionHasOneConsentOnly() {
        Timestamp now = Timestamp.from(Instant.parse("2026-10-03T12:00:00Z"));
        UUID session = UUID.randomUUID();
        String insert = "insert into assessment_consents (consent_id, session_id, attempt_id, student_id, "
                + "consent_version, accepted_at, text_hash, recorded_at) values (?, ?, 'a', 's', '1', ?, 'h', ?)";
        jdbc.update(insert, UUID.randomUUID(), session, now, now);

        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), session, now, now))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update(insert, UUID.randomUUID(), UUID.randomUUID(), now, now);
    }

    @Test
    void theSessionMigrationHasTheColumnsOfTheEntity() {
        assertThat(columnsOf("assessment_sessions"))
                .containsExactlyInAnyOrderElementsOf(mapped(AssessmentSessionEntity.class));
    }

    @Test
    void theConsentMigrationHasTheColumnsOfTheEntity() {
        assertThat(columnsOf("assessment_consents"))
                .containsExactlyInAnyOrderElementsOf(mapped(AssessmentConsentEntity.class));
    }

    @Test
    void authorIdentityColumnsAreAdditiveAndNullableOnAttempts() {
        assertThat(columnsOf("attempts")).contains("author_login", "author_email");
        assertThat(jdbc.queryForObject("select is_nullable from information_schema.columns "
                + "where lower(table_name) = 'attempts' and lower(column_name) = 'author_login'", String.class))
                .isEqualTo("YES");
        assertThat(jdbc.queryForObject("select is_nullable from information_schema.columns "
                + "where lower(table_name) = 'attempts' and lower(column_name) = 'author_email'", String.class))
                .isEqualTo("YES");
    }

    private List<String> columnsOf(String table) {
        return jdbc.queryForList("select lower(column_name) from information_schema.columns "
                + "where lower(table_name) = '" + table + "'", String.class);
    }

    private static List<String> mapped(Class<?> entity) {
        return Arrays.stream(entity.getDeclaredFields())
                .map(field -> field.getAnnotation(Column.class))
                .filter(column -> column != null)
                .map(Column::name)
                .toList();
    }
}
