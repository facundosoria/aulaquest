package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.services.impl.PostgresAdvisoryOutboxRelayLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Task #14249: two relay locks on one real PostgreSQL, standing for two instances of Mercado, never run together, and
 * the lock is free again after each run. Needs Docker; skipped without it.
 */
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Task #14249: the relay advisory lock on a real PostgreSQL")
class PostgresAdvisoryOutboxRelayLockPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private PostgresAdvisoryOutboxRelayLock instanceA;

    private PostgresAdvisoryOutboxRelayLock instanceB;

    @BeforeEach
    void twoInstancesOnTheSameDatabase() {
        instanceA = new PostgresAdvisoryOutboxRelayLock(dataSource());
        instanceB = new PostgresAdvisoryOutboxRelayLock(dataSource());
    }

    private static DriverManagerDataSource dataSource() {
        return new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    @Test
    @DisplayName("while A runs, B cannot; once A ends, B can")
    void whileOneRuns_theOther_should_miss() {
        AtomicBoolean bRanDuringA = new AtomicBoolean(true);
        AtomicInteger aRuns = new AtomicInteger();

        boolean aRan = instanceA.runExclusively(() -> {
            aRuns.incrementAndGet();
            bRanDuringA.set(instanceB.runExclusively(() -> { }));
        });

        assertThat(aRan).isTrue();
        assertThat(aRuns.get()).isEqualTo(1);
        assertThat(bRanDuringA.get()).as("B ran while A held the lock").isFalse();
        assertThat(instanceB.runExclusively(() -> { })).as("B after A ended").isTrue();
    }

    @Test
    @DisplayName("a run that throws still frees the lock for the other instance")
    void throwingRun_should_stillFreeTheLock() {
        assertThatThrownBy(() -> instanceA.runExclusively(() -> {
            throw new IllegalStateException("relay failed");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(instanceB.runExclusively(() -> { })).isTrue();
    }
}
