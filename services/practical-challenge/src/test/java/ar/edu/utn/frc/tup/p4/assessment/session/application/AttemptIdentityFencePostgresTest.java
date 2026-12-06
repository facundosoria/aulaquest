package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptAbortFenceEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptAbortFenceJpaRepository;
import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Applies the V165 fence migration against real PostgreSQL and exercises the
 * uniqueness/lock boundary the create/abort serialization relies on.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "spring.jpa.hibernate.ddl-auto=validate", "spring.flyway.enabled=true",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect", "spring.sql.init.mode=never",
        "spring.jpa.defer-datasource-initialization=false", "spring.datasource.driver-class-name=org.postgresql.Driver"})
class AttemptIdentityFencePostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AttemptIdentityFencePostgresTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AttemptIdentityFenceService service;

    @Autowired
    private AttemptAbortFenceJpaRepository fences;

    @Test
    void theFenceTableAndItsStateConstraintExist() {
        List<String> columns = jdbc.queryForList("select column_name from information_schema.columns "
                + "where table_name = 'attempt_abort_fences'", String.class);
        assertThat(columns).contains("id", "organization_id", "attempt_id", "state", "abort_key", "reason",
                "detail", "aborted_at", "created_at");

        String check = jdbc.queryForObject("select pg_get_constraintdef(oid) from pg_constraint "
                + "where conname = 'ck_attempt_abort_fence_state'", String.class);
        assertThat(check).contains("CREATING", "ABORTED");
        String unique = jdbc.queryForObject("select pg_get_constraintdef(oid) from pg_constraint "
                + "where conname = 'uq_attempt_abort_fence'", String.class);
        assertThat(unique).contains("organization_id", "attempt_id");
    }

    @Test
    void concurrentFenceReservationsKeepExactlyOneRow() throws Exception {
        UUID organization = UUID.randomUUID();
        String attemptId = UUID.randomUUID().toString();
        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = executor.submit(() -> {
                barrier.await();
                service.ensureFence(organization, attemptId, AttemptAbortFenceEntity.CREATING);
                return null;
            });
            Future<?> second = executor.submit(() -> {
                barrier.await();
                service.ensureFence(organization, attemptId, AttemptAbortFenceEntity.ABORTED);
                return null;
            });
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(fences.findByOrganizationIdAndAttemptId(organization, attemptId)).isPresent();
        assertThat(jdbc.queryForObject("select count(*) from attempt_abort_fences "
                + "where organization_id = ? and attempt_id = ?", Integer.class, organization, attemptId))
                .isEqualTo(1);
    }

    @Test
    void theFenceIsReadableAndLockableAcrossTransactions() {
        UUID organization = UUID.randomUUID();
        String attemptId = UUID.randomUUID().toString();
        service.ensureFence(organization, attemptId, AttemptAbortFenceEntity.ABORTED);

        AttemptAbortFenceEntity locked = service.inTransaction(() -> {
            AttemptAbortFenceEntity fence = service.lock(organization, attemptId);
            fence.recordAbort("key", "PROVIDER_TERMINAL_FAILURE", "detail", Instant.now());
            return service.save(fence);
        });

        assertThat(locked.getAbortKey()).isEqualTo("key");
        assertThat(locked.getState()).isEqualTo(AttemptAbortFenceEntity.ABORTED);
    }
}
