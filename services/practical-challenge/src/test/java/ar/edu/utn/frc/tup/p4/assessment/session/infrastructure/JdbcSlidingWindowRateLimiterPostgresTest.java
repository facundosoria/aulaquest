package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;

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
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PostgreSQL tests of the rate limit shared by every replica (V51, S3-HU16). */
@Testcontainers(disabledWithoutDocker = true)
class JdbcSlidingWindowRateLimiterPostgresTest {

    private static final Instant START = Instant.parse("2026-10-16T12:00:00Z");
    private static final int MAX_REQUESTS = 3;
    private static final Duration WINDOW = Duration.ofMinutes(1);
    private static final String BUCKET = "test-exchange";
    private static final String SOURCE = "203.0.113.7";

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(JdbcSlidingWindowRateLimiterPostgresTest.class);

    private static JdbcTemplate jdbcTemplate;
    private static DataSourceTransactionManager transactions;

    private TestClock clock;
    /** Two limiters on the same table stand for two replicas of the service. */
    private JdbcSlidingWindowRateLimiter replicaA;
    private JdbcSlidingWindowRateLimiter replicaB;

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
        jdbcTemplate.update("DELETE FROM assessment_rate_limit_hits");
        clock = new TestClock(START);
        replicaA = limiter(BUCKET);
        replicaB = limiter(BUCKET);
    }

    @Test
    @DisplayName("Two replicas count the requests of a source together, so the limit is not multiplied")
    void replicasShareTheCount() {
        replicaA.acquire(SOURCE);
        replicaB.acquire(SOURCE);
        replicaA.acquire(SOURCE);

        assertThatThrownBy(() -> replicaB.acquire(SOURCE))
                .isInstanceOf(SourceRateLimitedException.class)
                .satisfies(error -> assertThat(((SourceRateLimitedException) error).getRetryAfterSeconds())
                        .isEqualTo(60));
    }

    @Test
    @DisplayName("A refused request does not count, so waiting the advised time is enough")
    void refusedRequestsDoNotCount() {
        fill(replicaA);
        clock.advance(Duration.ofSeconds(20));
        assertThatThrownBy(() -> replicaB.acquire(SOURCE)).isInstanceOf(SourceRateLimitedException.class);
        assertThatThrownBy(() -> replicaB.acquire(SOURCE)).isInstanceOf(SourceRateLimitedException.class);

        clock.advance(Duration.ofSeconds(41));

        assertThatCode(() -> replicaB.acquire(SOURCE)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("The advised wait ends when the oldest request of the window leaves it")
    void advisesTheWaitOfTheOldestRequest() {
        replicaA.acquire(SOURCE);
        clock.advance(Duration.ofSeconds(10));
        replicaA.acquire(SOURCE);
        replicaA.acquire(SOURCE);
        clock.advance(Duration.ofMillis(15_500));

        assertThatThrownBy(() -> replicaB.acquire(SOURCE))
                .isInstanceOf(SourceRateLimitedException.class)
                .satisfies(error -> assertThat(((SourceRateLimitedException) error).getRetryAfterSeconds())
                        .isEqualTo(35));
    }

    @Test
    @DisplayName("A request released on one replica is given back to the count of every replica")
    void releasedRequestsDoNotCountOnAnyReplica() {
        for (int i = 0; i < 5; i++) {
            replicaA.acquire(SOURCE);
            replicaB.release(SOURCE);
        }

        fill(replicaB);
        assertThatThrownBy(() -> replicaA.acquire(SOURCE)).isInstanceOf(SourceRateLimitedException.class);
    }

    @Test
    @DisplayName("Releasing a key with no request inside the window changes nothing")
    void releasingAnUnknownKeyChangesNothing() {
        replicaA.release("198.51.100.77");

        assertThat(replicaA.trackedKeys()).isZero();
        fill(replicaA);
        assertThatThrownBy(() -> replicaB.acquire(SOURCE)).isInstanceOf(SourceRateLimitedException.class);
    }

    @Test
    @DisplayName("Sources and buckets are counted apart")
    void countsSourcesAndBucketsApart() {
        fill(replicaA);
        JdbcSlidingWindowRateLimiter otherLimit = limiter("test-ingestion");

        assertThatCode(() -> replicaB.acquire("198.51.100.9")).doesNotThrowAnyException();
        assertThatCode(() -> otherLimit.acquire(SOURCE)).doesNotThrowAnyException();
        assertThat(replicaA.trackedKeys()).isEqualTo(2);
        assertThat(otherLimit.trackedKeys()).isOne();
    }

    @Test
    @DisplayName("A key longer than the column is cut, and still counted as one key")
    void cutsLongKeys() {
        String longKey = "x".repeat(JdbcSlidingWindowRateLimiter.MAX_KEY_LENGTH + 20);
        for (int i = 0; i < MAX_REQUESTS; i++) {
            replicaA.acquire(longKey);
        }

        assertThatThrownBy(() -> replicaB.acquire(longKey.substring(0, JdbcSlidingWindowRateLimiter.MAX_KEY_LENGTH)))
                .isInstanceOf(SourceRateLimitedException.class);
    }

    @Test
    @DisplayName("Evicting forgets only the requests that left the window")
    void evictsOnlyOldRequests() {
        replicaA.acquire(SOURCE);
        clock.advance(Duration.ofSeconds(30));
        replicaA.acquire("198.51.100.9");
        clock.advance(Duration.ofSeconds(30));

        replicaB.evictIdle();

        assertThat(replicaA.trackedKeys()).isOne();
    }

    @Test
    @DisplayName("Parallel requests of one source on two replicas never get past the limit")
    void parallelRequestsNeverExceedTheLimit() throws Exception {
        int callers = 10;
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < callers; i++) {
            JdbcSlidingWindowRateLimiter replica = i % 2 == 0 ? replicaA : replicaB;
            tasks.add(() -> {
                start.await();
                try {
                    replica.acquire(SOURCE);
                    return true;
                } catch (SourceRateLimitedException refused) {
                    return false;
                }
            });
        }

        ExecutorService pool = Executors.newFixedThreadPool(callers);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (Callable<Boolean> task : tasks) {
                results.add(pool.submit(task));
            }
            start.countDown();
            long accepted = 0;
            for (Future<Boolean> result : results) {
                accepted += result.get(10, TimeUnit.SECONDS) ? 1 : 0;
            }
            assertThat(accepted).isEqualTo(MAX_REQUESTS);
        } finally {
            pool.shutdownNow();
        }
    }

    private JdbcSlidingWindowRateLimiter limiter(String bucket) {
        return new JdbcSlidingWindowRateLimiter(bucket, MAX_REQUESTS, WINDOW, jdbcTemplate, transactions, clock);
    }

    private void fill(JdbcSlidingWindowRateLimiter replica) {
        for (int i = 0; i < MAX_REQUESTS; i++) {
            replica.acquire(SOURCE);
        }
    }

    /** A clock the test moves by hand. */
    private static final class TestClock extends Clock {

        private Instant now;

        TestClock(Instant start) {
            this.now = start;
        }

        void advance(Duration duration) {
            this.now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
