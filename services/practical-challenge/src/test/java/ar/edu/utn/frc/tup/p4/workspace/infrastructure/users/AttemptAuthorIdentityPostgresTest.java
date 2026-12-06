package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Real PostgreSQL verification of the additive V21 attempt identity columns. */
@Testcontainers(disabledWithoutDocker = true)
class AttemptAuthorIdentityPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AttemptAuthorIdentityPostgresTest.class);

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrate() {
        DataSource source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(source);
    }

    @Test
    void authorLoginAndEmailRemainNullableForLegacyAttempts() {
        assertNullableColumn("author_login");
        assertNullableColumn("author_email");
    }

    private void assertNullableColumn(String columnName) {
        assertThat(jdbc.queryForObject("select is_nullable from information_schema.columns "
                + "where table_name = 'attempts' and column_name = ?", String.class, columnName)).isEqualTo("YES");
        assertThat(jdbc.queryForObject("select character_maximum_length from information_schema.columns "
                + "where table_name = 'attempts' and column_name = ?", Integer.class, columnName)).isEqualTo(255);
    }
}
