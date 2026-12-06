package ar.edu.utn.frc.tup.p4.assessment.gap.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import ar.edu.utn.frc.tup.p4.assessment.gap.application.GapDetectionService;
import ar.edu.utn.frc.tup.p4.assessment.gap.application.GapDetector;
import ar.edu.utn.frc.tup.p4.assessment.gap.application.GapSweeper;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.ChainLink;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapKind;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapStatus;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.TrackedGap;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;

import static org.assertj.core.api.Assertions.assertThat;

/** The sweep against PostgreSQL: read-only evidence in, idempotent gap rows out. */
@Testcontainers(disabledWithoutDocker = true)
class JdbcGapSourceAdapterPostgresTest {

    private static final String HASH = "a".repeat(64);

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(JdbcGapSourceAdapterPostgresTest.class);

    private static JdbcTemplate jdbcTemplate;

    @BeforeAll
    static void migratePostgres() {
        DataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Test
    @DisplayName("Repeated sweeps record a seq gap and a silence once, without touching the events")
    void sweepRecordsGapsIdempotently() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UUID sessionId = GapPostgresFixtures.insertSession(jdbcTemplate, now.minus(Duration.ofMinutes(5)), 25);
        for (long seq : new long[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 25}) {
            GapPostgresFixtures.insertClientEvent(jdbcTemplate, sessionId, seq, HASH, HASH);
        }
        JdbcGapRepositoryAdapter repository = new JdbcGapRepositoryAdapter(jdbcTemplate);
        JdbcGapSourceAdapter source = new JdbcGapSourceAdapter(jdbcTemplate);
        GapSweeper sweeper = new GapSweeper(source, new GapDetectionService(source, repository,
                new GapDetector(), properties()), Clock.fixed(now, ZoneOffset.UTC));

        sweeper.sweepGaps();
        sweeper.sweepGaps();

        assertThat(repository.findBySession(sessionId)).hasSize(2)
                .allSatisfy(tracked -> assertThat(tracked.status()).isEqualTo(GapStatus.UNEXPLAINED))
                .extracting(TrackedGap::gap)
                .anySatisfy(gap -> {
                    assertThat(gap.kind()).isEqualTo(GapKind.SEQ_GAP);
                    assertThat(gap.seqRange()).isEqualTo(new SeqRange(21, 24));
                })
                .anySatisfy(gap -> {
                    assertThat(gap.kind()).isEqualTo(GapKind.HEARTBEAT_GAP);
                    assertThat(gap.silence().from()).isEqualTo(now.minus(Duration.ofMinutes(5)));
                });
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM assessment_events WHERE session_id = ?",
                Integer.class, sessionId)).isEqualTo(21);
    }

    @Test
    @DisplayName("Only active sessions are watched, with their last signal and head")
    void listsActiveSessions() {
        Instant signal = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UUID sessionId = GapPostgresFixtures.insertSession(jdbcTemplate, signal, 7);
        jdbcTemplate.update("UPDATE assessment_sessions SET state = 'ENDED' WHERE session_id <> ?", sessionId);

        assertThat(new JdbcGapSourceAdapter(jdbcTemplate).activeSessions()).singleElement().satisfies(watch -> {
            assertThat(watch.sessionId()).isEqualTo(sessionId);
            assertThat(watch.lastSignalAt()).isEqualTo(signal);
            assertThat(watch.lastClientSeq()).isEqualTo(7);
        });
    }

    @Test
    @DisplayName("The hash links of a stored client event are read without padding")
    void readsClientEventLinks() {
        UUID sessionId = GapPostgresFixtures.insertSession(jdbcTemplate, null, 1);
        GapPostgresFixtures.insertClientEvent(jdbcTemplate, sessionId, 1, "b".repeat(64), HASH);
        JdbcGapSourceAdapter source = new JdbcGapSourceAdapter(jdbcTemplate);

        assertThat(source.clientEventLink(sessionId, 1)).contains(new ChainLink("b".repeat(64), HASH));
        assertThat(source.clientEventLink(sessionId, 2)).isEmpty();
    }

    private static AssessmentProperties properties() {
        return new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment", "env:PEPPER", 10,
                Duration.ofHours(1), new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)),
                SessionPropertiesFixture.defaults());
    }
}
