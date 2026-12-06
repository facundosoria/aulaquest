package ar.edu.utn.frc.tup.p4.assessment.gap.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.assessment.gap.application.EventChainFixture;
import ar.edu.utn.frc.tup.p4.assessment.gap.application.GapDetectionService;
import ar.edu.utn.frc.tup.p4.assessment.gap.application.GapDetector;
import ar.edu.utn.frc.tup.p4.assessment.gap.application.GapReconciliationService;
import ar.edu.utn.frc.tup.p4.assessment.gap.application.GapSweeper;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapKind;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapStatus;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.ReconciliationOutcome;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.TrackedGap;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BDD scenarios of US #6325 (Taiga #6328) end to end over PostgreSQL: detection by the sweep,
 * reconciliation by the service, and the append-only history left in the V16 tables.
 */
@Testcontainers(disabledWithoutDocker = true)
class GapScenariosPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(GapScenariosPostgresTest.class);

    private static JdbcTemplate jdbcTemplate;

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    private JdbcGapRepositoryAdapter repository;
    private GapSweeper sweeper;
    private GapReconciliationService reconciliation;

    @BeforeAll
    static void migratePostgres() {
        DataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @BeforeEach
    void wireTheModule() {
        jdbcTemplate.update("UPDATE assessment_sessions SET state = 'ENDED'");
        repository = new JdbcGapRepositoryAdapter(jdbcTemplate);
        JdbcGapSourceAdapter source = new JdbcGapSourceAdapter(jdbcTemplate);
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        sweeper = new GapSweeper(source, new GapDetectionService(source, repository, new GapDetector(),
                properties()), clock);
        reconciliation = new GapReconciliationService(repository, source, clock);
    }

    @Test
    @DisplayName("Given no heartbeat for three intervals, when the check runs, then an unexplained interval is recorded")
    void silenceBecomesAnUnexplainedInterval() {
        Instant lastSignal = now.minus(Duration.ofSeconds(60));
        UUID sessionId = GapPostgresFixtures.insertSession(jdbcTemplate, lastSignal, 0);

        sweeper.sweepGaps();

        assertThat(repository.findBySession(sessionId)).singleElement().satisfies(tracked -> {
            assertThat(tracked.status()).isEqualTo(GapStatus.UNEXPLAINED);
            assertThat(tracked.gap().kind()).isEqualTo(GapKind.HEARTBEAT_GAP);
            assertThat(tracked.gap().silence().from()).isEqualTo(lastSignal);
            assertThat(tracked.gap().silence().to()).isEqualTo(now);
        });
    }

    @Test
    @DisplayName("Given an unexplained gap, when the complete intact data arrives, then it is recovered without erasing history")
    void completeRecoveryKeepsTheOriginalGap() {
        UUID sessionId = GapPostgresFixtures.insertSession(jdbcTemplate, now, 25);
        List<ClientEventEnvelope> fill = storeChainWithHole(sessionId);
        sweeper.sweepGaps();
        AssessmentGap detected = singleSeqGap(sessionId);
        Map<String, Object> rowBefore = gapRow(detected.id());

        var result = reconciliation.reconcile(detected.id(), UUID.randomUUID(), fill);

        assertThat(result.outcome()).isEqualTo(ReconciliationOutcome.RECOVERED);
        assertThat(repository.findBySession(sessionId)).singleElement().satisfies(tracked -> {
            assertThat(tracked.status()).isEqualTo(GapStatus.RECONCILED);
            assertThat(tracked.gap()).isEqualTo(detected);
        });
        assertThat(gapRow(detected.id())).isEqualTo(rowBefore);
        assertThat(repository.findReconciliations(detected.id())).containsExactly(result);
    }

    @Test
    @DisplayName("Given an unexplained gap, when partial or altered data arrives, then it remains unexplained")
    void partialOrAlteredDataKeepsTheGapUnexplained() {
        UUID sessionId = GapPostgresFixtures.insertSession(jdbcTemplate, now, 25);
        List<ClientEventEnvelope> fill = storeChainWithHole(sessionId);
        sweeper.sweepGaps();
        AssessmentGap detected = singleSeqGap(sessionId);
        List<ClientEventEnvelope> altered = List.of(fill.get(0), fill.get(1),
                EventChainFixture.withAlteredPayload(fill.get(2)), fill.get(3));

        var partial = reconciliation.reconcile(detected.id(), UUID.randomUUID(), fill.subList(0, 2));
        var rejected = reconciliation.reconcile(detected.id(), UUID.randomUUID(), altered);

        assertThat(partial.outcome()).isEqualTo(ReconciliationOutcome.PARTIAL);
        assertThat(partial.recovered()).isEqualTo(new SeqRange(21, 22));
        assertThat(rejected.outcome()).isEqualTo(ReconciliationOutcome.REJECTED_ALTERED);
        assertThat(repository.findBySession(sessionId)).singleElement()
                .satisfies(tracked -> assertThat(tracked.status()).isEqualTo(GapStatus.UNEXPLAINED));
        assertThat(repository.findReconciliations(detected.id())).hasSize(2);
    }

    /** Stores seqs 1..20 and 25 of an intact chain and returns the missing events 21..24. */
    private static List<ClientEventEnvelope> storeChainWithHole(UUID sessionId) {
        List<ClientEventEnvelope> chain = EventChainFixture.chain(sessionId, 1, 25,
                AssessmentEventHasher.genesisHash());
        for (ClientEventEnvelope event : chain) {
            if (event.seq() <= 20 || event.seq() == 25) {
                GapPostgresFixtures.insertClientEvent(jdbcTemplate, sessionId, event.seq(), event.prevHash(),
                        event.hash());
            }
        }
        return chain.subList(20, 24);
    }

    private AssessmentGap singleSeqGap(UUID sessionId) {
        List<AssessmentGap> gaps = repository.findBySession(sessionId).stream().map(TrackedGap::gap)
                .filter(gap -> gap.kind() == GapKind.SEQ_GAP).toList();
        assertThat(gaps).singleElement()
                .satisfies(gap -> assertThat(gap.seqRange()).isEqualTo(new SeqRange(21, 24)));
        return gaps.get(0);
    }

    private static Map<String, Object> gapRow(UUID gapId) {
        return jdbcTemplate.queryForMap("SELECT * FROM assessment_gaps WHERE gap_id = ?", gapId);
    }

    private static AssessmentProperties properties() {
        return new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment", "env:PEPPER", 10,
                Duration.ofHours(1), new AssessmentProperties.Mock(false, Set.of(), Duration.ofHours(2)),
                SessionPropertiesFixture.defaults());
    }
}
