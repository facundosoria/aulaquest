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
 * Contract of the real Flyway script {@code V12}. The rest of the tests build the
 * schema from the entities (Hibernate create-drop), so nothing else would notice a
 * migration that drifts from them or loses a constraint. The script is run here, as
 * it is, on an H2 database in PostgreSQL mode, and its constraints are exercised.
 * It is not a PostgreSQL run: that needs Docker, which this project does not use.
 */
class PairingCodeSchemaContractTest {

    private static final String INSERT = "insert into assessment_pairing_codes (code_id, attempt_id, student_id, "
            + "code_hash, created_at, expires_at, live_attempt_id) values (?, ?, ?, ?, ?, ?, ?)";

    private DriverManagerDataSource dataSource;

    private JdbcTemplate jdbc;

    @BeforeEach
    void migrate() {
        dataSource = new DriverManagerDataSource("jdbc:h2:mem:schema-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V12__assessment_pairing_codes.sql"))
                .execute(dataSource);
        jdbc = new JdbcTemplate(dataSource);
    }

    @AfterEach
    void drop() {
        jdbc.execute("drop all objects");
    }

    private void insert(String attemptId, String codeHash, String liveAttemptId) {
        Timestamp now = Timestamp.from(Instant.parse("2026-10-03T12:00:00Z"));
        jdbc.update(INSERT, UUID.randomUUID(), attemptId, "student", codeHash, now, now, liveAttemptId);
    }

    @Test
    void anAttemptCannotHaveTwoLiveCodes() {
        insert("attempt-1", "hash-1", "attempt-1");

        assertThatThrownBy(() -> insert("attempt-1", "hash-2", "attempt-1"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void manyCodesCanBeNoLongerLiveForTheSameAttempt() {
        insert("attempt-1", "hash-1", null);
        insert("attempt-1", "hash-2", null);
        insert("attempt-1", "hash-3", "attempt-1");

        assertThat(jdbc.queryForObject("select count(*) from assessment_pairing_codes", Long.class)).isEqualTo(3);
    }

    @Test
    void differentAttemptsCanEachHaveALiveCode() {
        insert("attempt-1", "hash-1", "attempt-1");
        insert("attempt-2", "hash-2", "attempt-2");

        assertThat(jdbc.queryForObject("select count(*) from assessment_pairing_codes", Long.class)).isEqualTo(2);
    }

    @Test
    void aCodeHashIsUnique() {
        insert("attempt-1", "same-hash", null);

        assertThatThrownBy(() -> insert("attempt-2", "same-hash", null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theAttemptIsAPlainColumnWithoutAForeignKey() {
        insert("an-attempt-that-does-not-exist", "hash-1", null);

        Long foreignKeys = jdbc.queryForObject("select count(*) from information_schema.table_constraints "
                + "where lower(table_name) = 'assessment_pairing_codes' and constraint_type = 'FOREIGN KEY'",
                Long.class);
        assertThat(foreignKeys).isZero();
    }

    @Test
    void theMigrationHasTheColumnsOfTheEntity() {
        List<String> migrated = jdbc.queryForList("select lower(column_name) from information_schema.columns "
                + "where lower(table_name) = 'assessment_pairing_codes'", String.class);

        List<String> mapped = Arrays.stream(PairingCodeEntity.class.getDeclaredFields())
                .map(field -> field.getAnnotation(Column.class))
                .filter(column -> column != null)
                .map(Column::name)
                .toList();

        assertThat(migrated).containsExactlyInAnyOrderElementsOf(mapped);
    }
}
