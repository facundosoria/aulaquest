package ar.edu.utn.frc.tup.p4.challenges.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeAccess;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import java.sql.Connection;
import java.sql.DriverManager;
import ar.edu.utn.frc.tup.p4.challenges.ChallengeWebFixture;
import ar.edu.utn.frc.tup.p4.challenges.model.AcademicDefinition;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeWriteContentionException;
import ar.edu.utn.frc.tup.p4.shared.error.StaleVersionException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Exercises lock contention, telemetry outcomes, and version races against PostgreSQL. */
@SpringBootTest(classes = {ChallengeWebFixture.class, AcademicVersions.class, ChallengeWriteLock.class, ChallengeAccess.class}, properties = {
        "app.challenges.write-lock-timeout-ms=500",
        "app.challenges.write-slow-threshold-ms=2000",
        "spring.datasource.hikari.maximum-pool-size=5",
        "spring.jpa.show-sql=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ChallengeWriteLockRacesTest {
    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(ChallengeWriteLockRacesTest.class);

    /** SUT lock manager. */
    @Autowired
    ChallengeWriteLock challengeWriteLock;

    @Autowired
    ChallengeAccess challengeAccess;

    /** SUT version manager. */
    @Autowired
    AcademicVersions academicVersions;

    /** Challenge database repository. */
    @Autowired
    ChallengeRepository challengeRepository;

    /** Challenge version database repository. */
    @Autowired
    ChallengeVersionRepository challengeVersionRepository;

    /** Transaction manager for programmatic transactions. */
    @Autowired
    PlatformTransactionManager transactionManager;

    /** Application meter registry. */
    @Autowired
    MeterRegistry meterRegistry;

    /** Direct JDBC operations for fixture preparation. */
    @Autowired
    JdbcTemplate jdbcTemplate;

    /** Entity manager for JPA operations. */
    @Autowired
    EntityManager entityManager;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.execute("TRUNCATE challenge, challenge_version, practical_content_receipt CASCADE");
    }

    @Test
    void foreignChallengeIsMissingEvenWhileItsRowIsLocked() throws Exception {
        UUID challengeId = UUID.randomUUID();
        createChallenge(challengeId, UUID.randomUUID());
        try (Connection holder = DriverManager.getConnection(
                DATABASE.getJdbcUrl(), DATABASE.getUsername(), DATABASE.getPassword())) {
            holder.setAutoCommit(false);
            try (var query = holder.prepareStatement("SELECT id FROM challenge WHERE id = ? FOR UPDATE")) {
                query.setObject(1, challengeId);
                query.executeQuery().close();
                assertThatThrownBy(() -> newTransactionTemplate().execute(status -> challengeAccess.writableForUpdate(
                        challengeId, new CurrentUser(UUID.randomUUID(), true, UUID.randomUUID()))))
                        .isInstanceOf(ChallengeNotFoundException.class);
            } finally {
                holder.rollback();
            }
        }
    }

    @Test
    void acquireLockContentionTimesOutThrowsDomainContentionAndEmitsTelemetry() throws Exception {
        UUID authorId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        createChallenge(challengeId, authorId);

        long timeoutsBefore = countLockMetric("timeout");
        long acquiredBefore = countLockMetric("acquired");
        long commitsBefore = countDurationMetric("committed");
        long rollbacksBefore = countDurationMetric("rolled_back");

        CountDownLatch holderLocked = new CountDownLatch(1);
        CountDownLatch contenderFailed = new CountDownLatch(1);
        AtomicReference<Throwable> contenderException = new AtomicReference<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<?> holderFuture = pool.submit(() -> {
                TransactionTemplate tx = newTransactionTemplate();
                return tx.execute(status -> {
                    Optional<ChallengeEntity> locked = challengeWriteLock.acquire(challengeId);
                    assertThat(locked).isPresent();
                    holderLocked.countDown();
                    try {
                        assertThat(contenderFailed.await(5, TimeUnit.SECONDS)).isTrue();
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Holder thread interrupted", error);
                    }
                    return locked.get();
                });
            });

            assertThat(holderLocked.await(5, TimeUnit.SECONDS)).isTrue();

            Future<?> contenderFuture = pool.submit(() -> {
                TransactionTemplate tx = newTransactionTemplate();
                try {
                    tx.execute(status -> {
                        challengeWriteLock.acquire(challengeId);
                        return null;
                    });
                } catch (Throwable error) {
                    contenderException.set(error);
                } finally {
                    contenderFailed.countDown();
                }
            });

            contenderFuture.get(5, TimeUnit.SECONDS);
            holderFuture.get(5, TimeUnit.SECONDS);
        }

        assertThat(contenderException.get())
                .isNotNull()
                .isInstanceOf(ChallengeWriteContentionException.class);

        assertThat(countLockMetric("timeout")).isEqualTo(timeoutsBefore + 1);
        assertThat(countLockMetric("acquired")).isGreaterThanOrEqualTo(acquiredBefore + 1);
        assertThat(countDurationMetric("committed")).isGreaterThanOrEqualTo(commitsBefore + 1);
        assertThat(countDurationMetric("rolled_back")).isGreaterThanOrEqualTo(rollbacksBefore + 1);
    }

    @Test
    void acquireWithoutActiveSynchronizedTransactionFailsFast() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();

        assertThatThrownBy(() -> challengeWriteLock.acquire(UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Challenge writes require an active synchronized transaction");
    }

    @Test
    void acquireMissingChallengeRecordsMissingOutcomeAndReturnsEmpty() {
        UUID nonExistent = UUID.randomUUID();
        long missingBefore = countLockMetric("missing");

        TransactionTemplate tx = newTransactionTemplate();
        Optional<ChallengeEntity> result = tx.execute(status -> challengeWriteLock.acquire(nonExistent));

        assertThat(result).isEmpty();
        assertThat(countLockMetric("missing")).isEqualTo(missingBefore + 1);
    }

    @Test
    void challengeWriteLockConstructorValidatesArguments() {
        assertThatThrownBy(() -> new ChallengeWriteLock(challengeRepository, entityManager, meterRegistry, 0, 1000))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Challenge lock timeout and slow-write threshold must be positive milliseconds");

        assertThatThrownBy(() -> new ChallengeWriteLock(challengeRepository, entityManager, meterRegistry, -1, 1000))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Challenge lock timeout and slow-write threshold must be positive milliseconds");

        assertThatThrownBy(() -> new ChallengeWriteLock(challengeRepository, entityManager, meterRegistry, 1000, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Challenge lock timeout and slow-write threshold must be positive milliseconds");

        long overflowTimeout = (long) Integer.MAX_VALUE + 1;
        assertThatThrownBy(() -> new ChallengeWriteLock(challengeRepository, entityManager, meterRegistry, overflowTimeout, 1000))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Challenge lock timeout and slow-write threshold must be positive milliseconds");
    }

    @Test
    void concurrentVersionBumpThrowsStaleVersionExceptionWithExactDomainMessage() {
        UUID authorId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        createChallenge(challengeId, authorId);

        LocalDateTime now = LocalDateTime.now();
        AcademicDefinition def1 = sampleDefinition("Version 1 title");
        AcademicDefinition def2 = sampleDefinition("Version 2 title");

        TransactionTemplate tx = newTransactionTemplate();
        ChallengeVersionEntity v1 = tx.execute(status -> academicVersions.initial(challengeId, def1, authorId, now));
        assertThat(v1).isNotNull();
        assertThat(v1.getVersionNumber()).isEqualTo(1);

        ChallengeVersionEntity v2 = tx.execute(status ->
                academicVersions.next(v1, def2, Set.of(VersionedField.TITLE), authorId, now.plusMinutes(5)));
        assertThat(v2).isNotNull();
        assertThat(v2.getVersionNumber()).isEqualTo(2);

        AcademicDefinition conflictingDef = sampleDefinition("Conflicting edit");
        assertThatThrownBy(() -> tx.execute(status ->
                academicVersions.next(v1, conflictingDef, Set.of(VersionedField.TITLE), authorId, now.plusMinutes(10))))
                .isInstanceOf(StaleVersionException.class)
                .hasMessage("Otra edición ya creó la versión 2 del desafío " + challengeId
                        + ": hay que recargar el desafío y volver a editar")
                .hasCauseInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void racingThreadsForNextVersionOneWinsAndOtherReceivesStaleVersionException() throws Exception {
        UUID authorId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        createChallenge(challengeId, authorId);

        LocalDateTime now = LocalDateTime.now();
        AcademicDefinition initialDef = sampleDefinition("Base Version");

        TransactionTemplate tx = newTransactionTemplate();
        ChallengeVersionEntity baseVersion = tx.execute(status ->
                academicVersions.initial(challengeId, initialDef, authorId, now));
        assertThat(baseVersion).isNotNull();

        CountDownLatch thread1Inserted = new CountDownLatch(1);
        CountDownLatch allowThread1Commit = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger staleCount = new AtomicInteger();
        AtomicReference<StaleVersionException> staleException = new AtomicReference<>();
        AtomicReference<Throwable> thread1Failure = new AtomicReference<>();
        AtomicReference<Throwable> thread2Failure = new AtomicReference<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<?> thread1 = pool.submit(() -> {
                try {
                    TransactionTemplate workerTx = newTransactionTemplate();
                    workerTx.execute(status -> {
                        academicVersions.next(baseVersion, sampleDefinition("Edit from Thread 1"),
                                EnumSet.of(VersionedField.TITLE), authorId, now.plusMinutes(1));
                        thread1Inserted.countDown();
                        try {
                            assertThat(allowThread1Commit.await(5, TimeUnit.SECONDS))
                                    .as("Thread 1 waited for Thread 2 lock contention before committing")
                                    .isTrue();
                        } catch (InterruptedException error) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(
                                    "Thread 1 interrupted while holding uncommitted insert", error);
                        }
                        return null;
                    });
                    successCount.incrementAndGet();
                } catch (Throwable error) {
                    thread1Failure.set(error);
                }
            });

            assertThat(thread1Inserted.await(5, TimeUnit.SECONDS))
                    .as("Thread 1 must insert and flush version 2 before Thread 2 attempts it")
                    .isTrue();

            Future<?> thread2 = pool.submit(() -> {
                try {
                    TransactionTemplate workerTx = newTransactionTemplate();
                    workerTx.execute(status -> {
                        academicVersions.next(baseVersion, sampleDefinition("Edit from Thread 2"),
                                EnumSet.of(VersionedField.TITLE), authorId, now.plusMinutes(2));
                        return null;
                    });
                    successCount.incrementAndGet();
                } catch (StaleVersionException stale) {
                    staleCount.incrementAndGet();
                    staleException.set(stale);
                } catch (Throwable error) {
                    thread2Failure.set(error);
                }
            });

            try {
                awaitUncommittedLockContention(5, TimeUnit.SECONDS);
            } finally {
                allowThread1Commit.countDown();
            }

            thread1.get(5, TimeUnit.SECONDS);
            thread2.get(5, TimeUnit.SECONDS);
        }

        assertThat(thread1Failure.get()).isNull();
        assertThat(thread2Failure.get()).isNull();
        assertThat(successCount.get()).isEqualTo(1);
        assertThat(staleCount.get()).isEqualTo(1);
        assertThat(staleException.get())
                .isNotNull()
                .hasMessage("Otra edición ya creó la versión 2 del desafío " + challengeId
                        + ": hay que recargar el desafío y volver a editar")
                .hasCauseInstanceOf(DataIntegrityViolationException.class);

        List<ChallengeVersionEntity> history = tx.execute(status -> academicVersions.history(challengeId));
        assertThat(history).isNotNull().hasSize(2);
        assertThat(history.get(0).getVersionNumber()).isEqualTo(2);
        assertThat(history.get(1).getVersionNumber()).isEqualTo(1);
    }

    private void awaitUncommittedLockContention(long timeout, TimeUnit unit) {
        long deadline = System.nanoTime() + unit.toNanos(timeout);
        try {
            while (System.nanoTime() < deadline) {
                Integer waitingLocks = jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM pg_locks WHERE NOT granted", Integer.class);
                if (waitingLocks != null && waitingLocks > 0) {
                    return;
                }
                TimeUnit.MILLISECONDS.sleep(20);
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while polling pg_locks", error);
        }
        throw new AssertionError("Timed out waiting for concurrent transaction to block on unique index lock");
    }

    @Test
    void academicVersionsQueriesHandleMissingVersionsAndOrderedHistory() {
        UUID authorId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        createChallenge(challengeId, authorId);

        LocalDateTime now = LocalDateTime.now();
        TransactionTemplate tx = newTransactionTemplate();

        ChallengeVersionEntity v1 = tx.execute(status ->
                academicVersions.initial(challengeId, sampleDefinition("Version 1"), authorId, now));
        ChallengeVersionEntity v2 = tx.execute(status ->
                academicVersions.next(v1, sampleDefinition("Version 2"), Set.of(VersionedField.TITLE), authorId, now.plusMinutes(1)));

        assertThat(v2).isNotNull();
        assertThat(v2.getVersionNumber()).isEqualTo(2);

        ChallengeVersionEntity resolvedV1 = tx.execute(status -> academicVersions.numbered(challengeId, 1));
        assertThat(resolvedV1.getId()).isEqualTo(v1.getId());

        assertThatThrownBy(() -> tx.execute(status -> academicVersions.numbered(challengeId, 99)))
                .isInstanceOf(ChallengeVersionNotFoundException.class)
                .hasMessage("No existe la versión 99 del desafío " + challengeId);

        UUID missingVersionId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        AttemptEntity attemptWithMissingVersion = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(missingVersionId)
                .build();

        assertThatThrownBy(() -> tx.execute(status -> academicVersions.pinned(attemptWithMissingVersion)))
                .isInstanceOf(ChallengeVersionNotFoundException.class)
                .hasMessage("No existe la versión " + missingVersionId + " del intento " + attemptId);

        List<ChallengeVersionEntity> history = tx.execute(status -> academicVersions.history(challengeId));
        assertThat(history).extracting(ChallengeVersionEntity::getVersionNumber).containsExactly(2, 1);
    }

    @Test
    void academicVersionsInitialAndOverwriteLifecycle() {
        UUID authorId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        createChallenge(challengeId, authorId);

        LocalDateTime now = LocalDateTime.now();
        TransactionTemplate tx = newTransactionTemplate();

        ChallengeVersionEntity initial = tx.execute(status ->
                academicVersions.initial(challengeId, sampleDefinition("Initial Title"), authorId, now));
        assertThat(initial).isNotNull();
        assertThat(initial.getTitle()).isEqualTo("Initial Title");

        AcademicDefinition updatedDef = sampleDefinition("Overwritten Title");
        ChallengeVersionEntity overwritten = tx.execute(status ->
                academicVersions.overwrite(initial, updatedDef));
        assertThat(overwritten.getTitle()).isEqualTo("Overwritten Title");
        assertThat(overwritten.getVersionNumber()).isEqualTo(1);
    }

    private void createChallenge(UUID challengeId, UUID authorId) {
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.DRAFT)
                .currentVersion(1)
                .createdBy(authorId)
                .createdAt(LocalDateTime.now())
                .build();
        challengeRepository.saveAndFlush(challenge);
    }

    private TransactionTemplate newTransactionTemplate() {
        DefaultTransactionDefinition def = new DefaultTransactionDefinition();
        def.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return new TransactionTemplate(transactionManager, def);
    }

    private AcademicDefinition sampleDefinition(String title) {
        return new AcademicDefinition(
                title,
                "Description for " + title,
                ChallengeDifficulty.MEDIUM,
                3,
                70,
                null,
                null,
                ChallengeSettings.defaults(),
                XpSemantics.FLAT
        );
    }

    private long countLockMetric(String outcome) {
        Timer timer = meterRegistry.find("engine.challenge.lock.acquisition").tag("outcome", outcome).timer();
        return timer == null ? 0 : timer.count();
    }

    private long countDurationMetric(String outcome) {
        Timer timer = meterRegistry.find("engine.challenge.write.duration").tag("outcome", outcome).timer();
        return timer == null ? 0 : timer.count();
    }
}
