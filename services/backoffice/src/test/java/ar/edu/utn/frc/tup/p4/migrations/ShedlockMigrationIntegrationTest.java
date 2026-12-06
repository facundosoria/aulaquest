package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.configs.SchedulerLockConfig;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import javax.sql.DataSource;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V169 and the lock provider on PostgreSQL: while a replica holds a task, the
 * other one gets no lock for it, and the lock is free again once released.
 */
@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Integration tests for V169 shedlock on PostgreSQL")
class ShedlockMigrationIntegrationTest {

    private static final Duration AT_MOST = Duration.ofMinutes(5);

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    private static LockProvider lockProvider;

    /** Second replica: its own provider over its own connections. */
    private static LockProvider otherReplica;

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("administration", "reporting")
                .defaultSchema("administration")
                .locations("classpath:db/migration")
                .load()
                .migrate();
        DataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        lockProvider = new SchedulerLockConfig().lockProvider(dataSource);
        otherReplica = new SchedulerLockConfig().lockProvider(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
    }

    private static LockConfiguration lockOf(String name) {
        return new LockConfiguration(Instant.now(), name, AT_MOST, Duration.ZERO);
    }

    @Test
    @DisplayName("a task held by one replica cannot be taken by another until it is released")
    void lock_heldByOneReplica_isRefusedToTheOtherUntilReleased() {
        // GIVEN: the first replica takes the task
        Optional<SimpleLock> first = lockProvider.lock(lockOf("it-outbox"));
        assertThat(first).isPresent();

        // WHEN / THEN: a second replica asking at the same time gets nothing
        assertThat(lockProvider.lock(lockOf("it-outbox"))).isEmpty();

        // AND once the first one is done, the task can be taken again
        first.get().unlock();
        Optional<SimpleLock> afterRelease = lockProvider.lock(lockOf("it-outbox"));
        assertThat(afterRelease).isPresent();
        afterRelease.get().unlock();
    }

    @Test
    @DisplayName("locks of different tasks do not block each other")
    void lock_differentTasks_areIndependent() {
        // GIVEN / WHEN
        Optional<SimpleLock> outbox = lockProvider.lock(lockOf("it-task-a"));
        Optional<SimpleLock> cleanup = lockProvider.lock(lockOf("it-task-b"));

        // THEN
        assertThat(outbox).isPresent();
        assertThat(cleanup).isPresent();
        outbox.get().unlock();
        cleanup.get().unlock();
    }

    // Why the outbox publisher stops its batch before lockAtMostFor: the
    // lease is not renewed, so a replica still working past it no longer
    // excludes the other one.
    @Test
    @DisplayName("a second replica takes a task whose lease expired even if the first one is still running it")
    void lock_leaseExpiredWhileRunning_isTakenByTheOtherReplica() throws InterruptedException {
        // GIVEN: replica A holds the task with a short lease and does not release it
        LockConfiguration shortLease = new LockConfiguration(Instant.now(), "it-slow-task",
                Duration.ofSeconds(1), Duration.ZERO);
        Optional<SimpleLock> slow = lockProvider.lock(shortLease);
        assertThat(slow).isPresent();
        assertThat(otherReplica.lock(shortLease)).isEmpty();

        // WHEN: A keeps working past its lease
        Thread.sleep(1_500);

        // THEN: replica B gets the task while A would still be running
        Optional<SimpleLock> takenOver = otherReplica.lock(new LockConfiguration(Instant.now(), "it-slow-task",
                Duration.ofSeconds(1), Duration.ZERO));
        assertThat(takenOver).isPresent();
        takenOver.get().unlock();
    }
}
