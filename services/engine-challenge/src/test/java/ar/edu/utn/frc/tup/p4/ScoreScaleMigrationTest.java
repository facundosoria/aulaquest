package ar.edu.utn.frc.tup.p4;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** PostgreSQL must store scores and thresholds of a scale up to 1000. */
class ScoreScaleMigrationTest {
    @Test
    void scoresAndThresholdsAboveOneHundredFitTheSchema() {
        PostgresTestDatabase database = PostgresTestDatabase.forClass(ScoreScaleMigrationTest.class);
        Flyway.configure().dataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword())
                .locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                database.getJdbcUrl(), database.getUsername(), database.getPassword()));

        String scoreType = jdbc.queryForObject("SELECT format_type(atttypid, atttypmod) FROM pg_attribute "
                + "WHERE attrelid = 'attempt_result'::regclass AND attname = 'score'", String.class);
        assertThat(jdbc.queryForObject("SELECT CAST(1000 AS " + scoreType + ")", BigDecimal.class))
                .isEqualByComparingTo("1000");
        assertThat(jdbc.queryForObject("SELECT CAST(800.50 AS " + scoreType + ")", BigDecimal.class))
                .isEqualByComparingTo("800.50");

        String threshold = jdbc.queryForObject("SELECT pg_get_constraintdef(oid) FROM pg_constraint "
                + "WHERE conname = 'chk_challenge_version_threshold'", String.class);
        assertThat(threshold).contains("1000").doesNotContain(" 100)");
    }
}
