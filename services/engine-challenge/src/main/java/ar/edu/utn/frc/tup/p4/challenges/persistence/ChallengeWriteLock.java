package ar.edu.utn.frc.tup.p4.challenges.persistence;

import ar.edu.utn.frc.tup.p4.shared.error.ChallengeWriteContentionException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import io.micrometer.core.instrument.LongTaskTimer;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.persistence.EntityManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Bounds challenge lock waits and observes their caller transactions. */
@Component
public class ChallengeWriteLock {
    /** Slow writes are logged without SQL, identities, or request bodies. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChallengeWriteLock.class);
    /** Common label for acquisition and transaction classification. */
    private static final String OUTCOME_TAG = "outcome";
    /** Shared challenge row-lock query. */
    private final ChallengeRepository challenges;
    /** Transaction-bound PostgreSQL session. */
    private final EntityManager entityManager;
    /** Existing application telemetry registry. */
    private final MeterRegistry meters;
    /** Maximum wait for a lock in the caller transaction. */
    private final long lockTimeoutMs;
    /** Operational threshold, not a transaction abort deadline. */
    private final long slowWriteThresholdMs;
    /** Includes time spent acquiring locks and waiting for remote calls. */
    private final LongTaskTimer activeWrites;
    /** Acquisitions in flight, including uncontended database query time. */
    private final LongTaskTimer activeAcquisitions;

    /** Creates the capability-local lock policy.
     * @param repository challenge persistence
     * @param persistenceContext caller transaction's entity manager
     * @param registry application metrics
     * @param timeoutMs bounded lock wait
     * @param slowThresholdMs slow-write warning threshold */
    public ChallengeWriteLock(ChallengeRepository repository, EntityManager persistenceContext, MeterRegistry registry,
            @Value("${app.challenges.write-lock-timeout-ms:1000}") long timeoutMs,
            @Value("${app.challenges.write-slow-threshold-ms:2000}") long slowThresholdMs) {
        if (timeoutMs <= 0 || timeoutMs > Integer.MAX_VALUE || slowThresholdMs <= 0) {
            throw new IllegalArgumentException("Challenge lock timeout and slow-write threshold must be positive milliseconds");
        }
        challenges = repository;
        entityManager = persistenceContext;
        meters = registry;
        lockTimeoutMs = timeoutMs;
        slowWriteThresholdMs = slowThresholdMs;
        activeWrites = LongTaskTimer.builder("engine.challenge.write.active").register(meters);
        activeAcquisitions = LongTaskTimer.builder("engine.challenge.lock.active").register(meters);
        // Register zero counters so alert queries can observe the first failure.
        for (String outcome : List.of("acquired", "missing", "timeout", "failure")) {
            meters.timer("engine.challenge.lock.acquisition", OUTCOME_TAG, outcome);
        }
        for (String outcome : List.of("committed", "rolled_back", "unknown")) {
            meters.timer("engine.challenge.write.duration", OUTCOME_TAG, outcome);
        }
    }

    /** Acquires a challenge lock without starting or committing another transaction.
     * The returned entity is refreshed, so a read made before the lock
     * still observes the state this lock serializes.
     * @param id challenge identity
     * @return locked identity, if present
     */
    public Optional<ChallengeEntity> acquire(UUID id) {
        return acquire(() -> challenges.findByIdForUpdate(id));
    }

    /** Acquires a writer lock only for a row of the authenticated organization.
     * @param id challenge identity
     * @param organizationId authenticated organization
     * @return locked challenge, or empty for a missing or foreign row
     */
    public Optional<ChallengeEntity> acquire(UUID id, UUID organizationId) {
        return acquire(() -> challenges.findByIdAndOrganizationIdForUpdate(id, organizationId));
    }

    private Optional<ChallengeEntity> acquire(Supplier<Optional<ChallengeEntity>> query) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Challenge writes require an active synchronized transaction");
        }
        observeTransaction();
        Timer.Sample duration = Timer.start(meters);
        LongTaskTimer.Sample active = activeAcquisitions.start();
        String outcome = "failure";
        try {
            // LOCAL settings reset when this transaction ends.
            entityManager.createNativeQuery("SELECT set_config('lock_timeout', :timeout, true)")
                    .setParameter("timeout", lockTimeoutMs + "ms").getSingleResult();
            Optional<ChallengeEntity> challenge = query.get();
            outcome = challenge.isPresent() ? "acquired" : "missing";
            // A request may have read the challenge before locking it: the lock only
            // serializes writes that observe the state it is serializing.
            challenge.ifPresent(entityManager::refresh);
            return challenge;
        } catch (PessimisticLockingFailureException failure) {
            if (isLockTimeout(failure)) {
                outcome = "timeout";
                throw new ChallengeWriteContentionException(failure);
            }
            throw failure;
        } finally {
            active.stop();
            duration.stop(meters.timer("engine.challenge.lock.acquisition", OUTCOME_TAG, outcome));
        }
    }

    private boolean isLockTimeout(Throwable failure) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(failure);
        return cause instanceof SQLException sql && "55P03".equals(sql.getSQLState());
    }

    private void observeTransaction() {
        if (TransactionSynchronizationManager.hasResource(this)) {
            return;
        }
        Object resourceKey = this;
        TransactionSynchronizationManager.bindResource(resourceKey, Boolean.TRUE);
        Timer.Sample duration = Timer.start(meters);
        LongTaskTimer.Sample active = activeWrites.start();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void suspend() {
                TransactionSynchronizationManager.unbindResource(resourceKey);
            }

            @Override
            public void resume() {
                TransactionSynchronizationManager.bindResource(resourceKey, Boolean.TRUE);
            }

            @Override
            public void afterCompletion(int status) {
                TransactionSynchronizationManager.unbindResource(resourceKey);
                active.stop();
                String outcome = switch (status) {
                    case STATUS_COMMITTED -> "committed";
                    case STATUS_ROLLED_BACK -> "rolled_back";
                    default -> "unknown";
                };
                long elapsed = duration.stop(meters.timer("engine.challenge.write.duration", OUTCOME_TAG, outcome));
                long elapsedMs = TimeUnit.NANOSECONDS.toMillis(elapsed);
                if (elapsedMs >= slowWriteThresholdMs) {
                    LOGGER.warn("CHALLENGE_WRITE_SLOW outcome={} durationMs={}", outcome, elapsedMs);
                }
            }
        });
    }
}
