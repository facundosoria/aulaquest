package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsumedSignatureChallenge;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.IssuedSignatureChallenge;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** PostgreSQL tests of the shared device proof challenges (V51, S3-HU16). */
@Testcontainers(disabledWithoutDocker = true)
class JdbcSignatureChallengeStorePostgresTest {

    private static final Instant NOW = Instant.parse("2026-10-16T12:00:00Z");
    private static final Duration TTL = Duration.ofSeconds(60);
    private static final String SESSION = "6f1c2b9e-1d2a-4c3b-9e8f-0a1b2c3d4e5f";
    private static final String ATTEMPT = "attempt-1";

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(JdbcSignatureChallengeStorePostgresTest.class);

    private static JdbcTemplate jdbcTemplate;
    private static DataSourceTransactionManager transactions;

    /** Two stores on the same tables stand for two replicas of the service. */
    private JdbcSignatureChallengeStore replicaA;
    private JdbcSignatureChallengeStore replicaB;

    @BeforeAll
    static void migratePostgres() {
        DataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbcTemplate = new JdbcTemplate(dataSource);
        transactions = new DataSourceTransactionManager(dataSource);
    }

    @BeforeEach
    void emptyTable() {
        jdbcTemplate.update("DELETE FROM assessment_signature_challenges");
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        replicaA = new JdbcSignatureChallengeStore(jdbcTemplate, transactions, clock);
        replicaB = new JdbcSignatureChallengeStore(jdbcTemplate, transactions, clock);
    }

    @Test
    @DisplayName("A challenge issued by one replica is consumed by another, with what it was bound to")
    void consumesOnAnotherReplica() {
        IssuedSignatureChallenge issued = replicaA.issue(SESSION, ATTEMPT, NOW, TTL);

        Optional<ConsumedSignatureChallenge> consumed = replicaB.consume(issued.challengeId(), NOW.plusSeconds(5));

        assertThat(issued.challenge()).hasSize(43);
        assertThat(issued.expiresAt()).isEqualTo(NOW.plus(TTL));
        assertThat(consumed).hasValueSatisfying(challenge -> {
            assertThat(challenge.challengeId()).isEqualTo(issued.challengeId());
            assertThat(challenge.sessionId()).isEqualTo(SESSION);
            assertThat(challenge.attemptId()).isEqualTo(ATTEMPT);
            assertThat(challenge.challenge()).isEqualTo(issued.challenge());
            assertThat(challenge.expiresAt()).isEqualTo(issued.expiresAt());
        });
    }

    @Test
    @DisplayName("A challenge is consumed once, whichever replica tries again")
    void consumesOnce() {
        IssuedSignatureChallenge issued = replicaA.issue(SESSION, ATTEMPT, NOW, TTL);

        assertThat(replicaA.consume(issued.challengeId(), NOW)).isPresent();
        assertThat(replicaA.consume(issued.challengeId(), NOW)).isEmpty();
        assertThat(replicaB.consume(issued.challengeId(), NOW)).isEmpty();
    }

    @Test
    @DisplayName("An expired challenge is refused and removed, so it cannot be tried again")
    void refusesAndRemovesAnExpiredChallenge() {
        IssuedSignatureChallenge issued = replicaA.issue(SESSION, ATTEMPT, NOW, TTL);

        assertThat(replicaB.consume(issued.challengeId(), NOW.plus(TTL))).isEmpty();
        assertThat(storedChallenges()).isZero();
    }

    @Test
    @DisplayName("An unknown, blank or missing identifier consumes nothing")
    void refusesUnknownIdentifiers() {
        replicaA.issue(SESSION, ATTEMPT, NOW, TTL);

        assertThat(replicaA.consume("00000000-0000-0000-0000-000000000000", NOW)).isEmpty();
        assertThat(replicaA.consume(" ", NOW)).isEmpty();
        assertThat(replicaA.consume(null, NOW)).isEmpty();
        assertThat(storedChallenges()).isOne();
    }

    @Test
    @DisplayName("Of many parallel consumptions on two replicas, exactly one wins")
    void exactlyOneParallelConsumptionWins() throws Exception {
        IssuedSignatureChallenge issued = replicaA.issue(SESSION, ATTEMPT, NOW, TTL);
        int callers = 8;
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < callers; i++) {
            JdbcSignatureChallengeStore replica = i % 2 == 0 ? replicaA : replicaB;
            tasks.add(() -> {
                start.await();
                return replica.consume(issued.challengeId(), NOW).isPresent();
            });
        }

        ExecutorService pool = Executors.newFixedThreadPool(callers);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (Callable<Boolean> task : tasks) {
                results.add(pool.submit(task));
            }
            start.countDown();
            long winners = 0;
            for (Future<Boolean> result : results) {
                winners += result.get(10, TimeUnit.SECONDS) ? 1 : 0;
            }
            assertThat(winners).isOne();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("The clean-up deletes only the challenges whose time to live is over")
    void deletesOnlyExpiredChallenges() {
        replicaA.issue(SESSION, ATTEMPT, NOW.minus(TTL).minusSeconds(1), TTL);
        replicaA.issue(SESSION, ATTEMPT, NOW.minus(TTL), TTL);
        IssuedSignatureChallenge live = replicaA.issue(SESSION, ATTEMPT, NOW, TTL);

        int deleted = replicaB.deleteExpired();

        assertThat(deleted).isEqualTo(2);
        assertThat(replicaA.consume(live.challengeId(), NOW)).isPresent();
    }

    private static int storedChallenges() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM assessment_signature_challenges", Integer.class);
        return count == null ? 0 : count;
    }
}
