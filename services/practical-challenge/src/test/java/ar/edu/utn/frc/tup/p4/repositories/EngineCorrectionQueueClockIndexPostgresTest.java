package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V173 sobre PostgreSQL real: el índice por expresión coincide con el filtro y el orden
 * del sweeper. Recomendación para la PR: activar pg_stat_statements en dev para identificar
 * qué consulta genera el volumen real de seq scans antes de cualquier otro cambio.
 */
@Testcontainers(disabledWithoutDocker = true)
class EngineCorrectionQueueClockIndexPostgresTest {

    private static final String INDEX_NAME = "idx_engine_corrections_status_queue_clock";
    private static final int ROW_COUNT = 400;
    private static final Instant CREATED = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant REQUEUED = Instant.parse("2026-06-01T00:00:00Z");
    private static final String QUEUE_CLOCK = "coalesce(queued_at, creation_datetime)";
    private static final String SWEEPER_QUERY = "SELECT engine_correction_id FROM engine_corrections "
            + "WHERE status = 'PARTIAL' AND " + QUEUE_CLOCK + " < now() "
            + "ORDER BY " + QUEUE_CLOCK + " ASC LIMIT 50";

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(EngineCorrectionQueueClockIndexPostgresTest.class);

    private JdbcTemplate jdbc;

    @BeforeEach
    void migratesAndSeeds() {
        DriverManagerDataSource source = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway flyway = Flyway.configure().dataSource(source)
                .locations("classpath:db/migration").cleanDisabled(false).load();
        flyway.clean();
        flyway.migrate();
        jdbc = new JdbcTemplate(source);
        seedCorrections();
    }

    @Test
    void theMigrationCreatesAnIndexOnTheExactQueueClockExpression() {
        String definition = jdbc.queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE schemaname = current_schema() AND indexname = ?",
                String.class, INDEX_NAME);

        assertThat(definition).isNotNull();
        assertThat(definition.toLowerCase(Locale.ROOT)).contains(QUEUE_CLOCK);
    }

    @Test
    void theSweeperQueryUsesTheNewIndexWhenSequentialScansAreDisabled() {
        jdbc.execute("ANALYZE engine_corrections");

        String plan = explainWithSequentialScansDisabled();

        assertThat(plan).contains(INDEX_NAME).doesNotContain("Seq Scan");
    }

    @Test
    void theSweeperQueryStillReturnsRowsOrderedByTheQueueClock() {
        List<String> ids = jdbc.queryForList(SWEEPER_QUERY, String.class);
        List<Timestamp> clocks = jdbc.queryForList(
                "SELECT " + QUEUE_CLOCK + " FROM engine_corrections "
                        + "WHERE status = 'PARTIAL' AND " + QUEUE_CLOCK + " < now() "
                        + "ORDER BY " + QUEUE_CLOCK + " ASC LIMIT 50",
                Timestamp.class);

        assertThat(ids).hasSize(50).doesNotHaveDuplicates();
        assertThat(clocks).hasSize(50).isSorted();
    }

    private String explainWithSequentialScansDisabled() {
        return jdbc.execute((ConnectionCallback<String>) connection -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET enable_seqscan = off");
                StringBuilder text = new StringBuilder();
                try (ResultSet rows = statement.executeQuery("EXPLAIN " + SWEEPER_QUERY)) {
                    while (rows.next()) {
                        text.append(rows.getString(1)).append('\n');
                    }
                }
                statement.execute("RESET enable_seqscan");
                return text.toString();
            }
        });
    }

    /** Inserta correcciones con y sin reencolado; las FK no importan para el plan. */
    private void seedCorrections() {
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET session_replication_role = replica");
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO engine_corrections (engine_correction_id, attempt_id, evaluation_profile_id, "
                            + "status, creation_datetime, queued_at) VALUES (?, ?, ?, ?, ?, ?)")) {
                for (int index = 0; index < ROW_COUNT; index++) {
                    insert.setObject(1, UUID.randomUUID());
                    insert.setString(2, UUID.randomUUID().toString());
                    insert.setObject(3, UUID.randomUUID());
                    insert.setString(4, index % 5 == 0 ? "COMPLETED" : "PARTIAL");
                    insert.setTimestamp(5, Timestamp.from(CREATED.minusSeconds(index)));
                    if (index % 3 == 0) {
                        insert.setTimestamp(6, Timestamp.from(REQUEUED.minusSeconds(index)));
                    } else {
                        insert.setNull(6, Types.TIMESTAMP_WITH_TIMEZONE);
                    }
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET session_replication_role = DEFAULT");
            }
            return null;
        });
    }
}
