package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The outbox observability query on the production Flyway schema (V53 failed
 * index) of a real Postgres: grouping and the literal flag predicates that let
 * the partial index apply.
 * {@code disabledWithoutDocker = true}.
 */
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestPropertySource(properties = {"spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=validate",
    "spring.jpa.defer-datasource-initialization=false"})
@DisplayName("Outbox failure query on the Flyway schema")
class OutboxEventRepositoryFlywayPostgresTest {

    private static final Instant T0 = Instant.parse("2026-10-01T12:00:00Z");
    private static final String GOAL = OutboxEventEntity.AGGREGATE_GOAL;
    private static final String EVENT = "HOLD_CREATE_REQUESTED";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    private ListAppender<ILoggingEvent> sqlLog;

    private Level previousLevel;

    @BeforeEach
    void cleanTableAndCaptureSql() {
        outboxEventRepository.deleteAll();
        Logger logger = (Logger) LoggerFactory.getLogger("org.hibernate.SQL");
        previousLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        sqlLog = new ListAppender<>();
        sqlLog.start();
        logger.addAppender(sqlLog);
    }

    @AfterEach
    void releaseSqlCapture() {
        Logger logger = (Logger) LoggerFactory.getLogger("org.hibernate.SQL");
        logger.detachAppender(sqlLog);
        logger.setLevel(previousLevel);
    }

    private OutboxEventEntity save(UUID id, String aggregateType, long aggregateId, String eventType,
            Instant createdAt, boolean processed, boolean failed) {
        return outboxEventRepository.save(OutboxEventEntity.builder()
                .organizationId(TestOrganizations.ORG_A)
                .id(id)
                .aggregateType(aggregateType)
                .aggregateId(aggregateId)
                .topic("accounting.events")
                .eventType(eventType)
                .payload("{\"event_id\":\"" + id + "\"}")
                .createdAt(createdAt.truncatedTo(ChronoUnit.MICROS))
                .processed(processed)
                .failed(failed)
                .build());
    }

    private List<String> capturedSql() {
        return sqlLog.list.stream().map(ILoggingEvent::getFormattedMessage).map(String::toLowerCase).toList();
    }

    @Test
    @DisplayName("failed summary: groups failed, unprocessed rows by aggregate and ignores retired and pending rows")
    void summarizeFailedRows_shouldGroupFailedUnprocessedRowsByAggregate() {
        save(UUID.randomUUID(), GOAL, 1L, EVENT, T0.plusSeconds(10), false, true);
        save(UUID.randomUUID(), GOAL, 2L, EVENT, T0, false, true);
        save(UUID.randomUUID(), OutboxEventEntity.AGGREGATE_ORDER, 3L, "HOLD_CREATE_REQUESTED",
                T0.plusSeconds(20), false, true);
        save(UUID.randomUUID(), GOAL, 4L, EVENT, T0.minusSeconds(100), true, true);
        save(UUID.randomUUID(), GOAL, 5L, EVENT, T0.minusSeconds(200), false, false);

        List<OutboxEventRepository.FailedOutboxSummary> summary = outboxEventRepository.summarizeFailedRows();

        assertThat(summary).hasSize(2);
        assertThat(summary).filteredOn(s -> GOAL.equals(s.getAggregateType())).singleElement().satisfies(s -> {
            assertThat(s.getFailed()).isEqualTo(2L);
            assertThat(s.getOldestCreatedAt()).isEqualTo(T0);
        });
        assertThat(summary).filteredOn(s -> "ORDER".equals(s.getAggregateType())).singleElement().satisfies(s -> {
            assertThat(s.getFailed()).isEqualTo(1L);
            assertThat(s.getOldestCreatedAt()).isEqualTo(T0.plusSeconds(20));
        });
    }

    @Test
    @DisplayName("failed summary: a table without failed rows yields no group")
    void summarizeFailedRows_shouldBeEmpty_whenNoFailedRows() {
        save(UUID.randomUUID(), GOAL, 1L, EVENT, T0, false, false);

        assertThat(outboxEventRepository.summarizeFailedRows()).isEmpty();
    }

    @Test
    @DisplayName("generated SQL: both flag predicates are literals, so the partial index can apply")
    void queries_shouldRenderTheFlagPredicatesAsLiterals() {
        outboxEventRepository.summarizeFailedRows();

        List<String> sql = capturedSql().stream().filter(s -> s.contains("outbox_events")).toList();

        assertThat(sql).hasSize(1);
        assertThat(sql.get(0)).containsPattern("failed\\s*=\\s*true").containsPattern("processed\\s*=\\s*false");
    }

    @Test
    @DisplayName("plans: the failed summary uses V53")
    void plans_shouldUseTheIndexesWithSeqScanOff() throws SQLException {
        for (int i = 0; i < 30; i++) {
            save(UUID.randomUUID(), GOAL, i, EVENT, T0.plusSeconds(i), false, i % 3 == 0);
        }
        jdbc.execute("analyze outbox_events");

        String failedPlan = explain("select aggregate_type, count(*), min(created_at) from outbox_events "
                + "where failed = true and processed = false group by aggregate_type");
        assertThat(failedPlan).contains("idx_outbox_events_failed");
    }

    /** Runs EXPLAIN with sequential scans disabled on one connection and returns the plan text. */
    private String explain(String sql) throws SQLException {
        List<String> lines = new ArrayList<>();
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("set enable_seqscan = off");
            try (ResultSet rs = statement.executeQuery("explain " + sql)) {
                while (rs.next()) {
                    lines.add(rs.getString(1));
                }
            }
        }
        return String.join("\n", lines);
    }
}
