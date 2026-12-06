package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The real migrations on a fresh PostgreSQL leave the template commit of a bug-fix preview where
 * {@link BugFixPreviewEntity} maps it: a nullable {@code varchar(40)}, so the rows written before it was captured stay
 * valid. Skipped when Docker is not available, like the other PostgreSQL tests.
 */
@Testcontainers(disabledWithoutDocker = true)
@SuppressWarnings("PMD.CommentSize")
class BugFixPreviewTemplateCommitMigrationPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(BugFixPreviewTemplateCommitMigrationPostgresTest.class);

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrateToTheLatest() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
    }

    @Test
    void theTemplateCommitIsANullableShaColumnOfThePreviews() {
        List<Map<String, Object>> columns = jdbc.queryForList(
                "select data_type, character_maximum_length, is_nullable from information_schema.columns"
                        + " where table_name = 'bug_fix_previews' and column_name = 'template_commit_sha'");

        assertThat(columns).hasSize(1);
        assertThat(columns.get(0)).containsEntry("data_type", "character varying")
                .containsEntry("character_maximum_length", 40).containsEntry("is_nullable", "YES");
    }
}
