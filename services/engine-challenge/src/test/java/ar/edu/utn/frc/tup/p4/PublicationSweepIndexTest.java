package ar.edu.utn.frc.tup.p4;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** PostgreSQL plans must cover publication candidates without an opening date. */
class PublicationSweepIndexTest {
    @Test
    void publicationSweepUsesIndexForDraftsWithoutOpeningDate() throws Exception {
        PostgresTestDatabase database = PostgresTestDatabase.forClass(PublicationSweepIndexTest.class);
        Flyway.configure().dataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword())
                .locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                database.getJdbcUrl(), database.getUsername(), database.getPassword()));
        jdbc.execute("INSERT INTO challenge (id, organization_id, author_id, type, status, created_by, auto_publish, "
                + "created_at) SELECT md5(i::text)::uuid, '" + TestOrganizations.TEST_ORGANIZATION + "', "
                + "md5(i::text)::uuid, 'THEORETICAL', 'DRAFT', md5(i::text)::uuid, i % 100 = 0, "
                + "now() - i * interval '1 minute' FROM generate_series(1,10000) i");
        jdbc.execute("ANALYZE challenge");
        String plan = String.join("\n", jdbc.queryForList("EXPLAIN SELECT id FROM challenge WHERE status = 'DRAFT' "
                + "AND auto_publish = true AND (opening_retry_at IS NULL OR opening_retry_at <= now()) "
                + "ORDER BY COALESCE(opening_retry_at, created_at) LIMIT 10", String.class));
        assertThat(plan).contains("idx_challenge_publication_sweep");
        try (Connection connection = jdbc.getDataSource().getConnection();
                Statement statement = connection.createStatement()) {
            statement.execute("SET plan_cache_mode = force_generic_plan");
            statement.execute("PREPARE audit_sweep(varchar, timestamp) AS SELECT id FROM challenge "
                    + "WHERE status = $1 AND auto_publish = true "
                    + "AND (opening_retry_at IS NULL OR opening_retry_at <= $2) "
                    + "ORDER BY COALESCE(opening_retry_at, created_at) LIMIT 10");
            StringBuilder genericPlan = new StringBuilder();
            try (ResultSet rows = statement.executeQuery("EXPLAIN EXECUTE audit_sweep('DRAFT', now()::timestamp)")) {
                while (rows.next()) {
                    genericPlan.append(rows.getString(1)).append('\n');
                }
            }
            assertThat(genericPlan.toString()).contains("idx_challenge_publication_sweep");
        }
    }
}
