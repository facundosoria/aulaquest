package ar.edu.utn.frc.tup.p4.challenges.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeWriteContentionException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class ChallengeWriteLockTest {

    private static final UUID ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private final ChallengeRepository challenges = mock(ChallengeRepository.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final Query query = mock(Query.class);
    private final MeterRegistry meters = new SimpleMeterRegistry();
    private ChallengeWriteLock lock;

    @BeforeEach
    void setUp() {
        lock = new ChallengeWriteLock(challenges, entityManager, meters, 250, 10_000);
        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
        when(query.setParameter("timeout", "250ms")).thenReturn(query);
        when(query.getSingleResult()).thenReturn("250ms");
    }

    @AfterEach
    void clearTransactionState() {
        TransactionSynchronizationManager.clear();
        meters.close();
    }

    @Test
    void acquireRequiresSynchronizedTransaction() {
        assertThatThrownBy(() -> lock.acquire(ID)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("active synchronized transaction");
        verify(challenges, never()).findByIdForUpdate(ID);
    }

    @Test
    void acquireReturnsPresentOrMissingAndRegistersOneTransactionObserver() {
        beginTransaction();
        ChallengeEntity challenge = ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(ID).build();
        when(challenges.findByIdForUpdate(ID)).thenReturn(Optional.of(challenge), Optional.empty());

        assertThat(lock.acquire(ID)).contains(challenge);
        assertThat(lock.acquire(ID)).isEmpty();
        assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
        assertThat(meters.get("engine.challenge.lock.acquisition").tag("outcome", "acquired").timer().count())
                .isEqualTo(1);
        assertThat(meters.get("engine.challenge.lock.acquisition").tag("outcome", "missing").timer().count())
                .isEqualTo(1);
        verify(query, times(2)).getSingleResult();
        TransactionSynchronization synchronization = TransactionSynchronizationManager.getSynchronizations().get(0);
        synchronization.suspend();
        assertThat(TransactionSynchronizationManager.hasResource(lock)).isFalse();
        synchronization.resume();
        assertThat(TransactionSynchronizationManager.hasResource(lock)).isTrue();
        complete(TransactionSynchronization.STATUS_COMMITTED);
        assertThat(meters.get("engine.challenge.write.duration").tag("outcome", "committed").timer().count())
                .isEqualTo(1);
    }

    @Test
    void lockTimeoutIsTranslatedAndOtherPessimisticFailuresArePreserved() {
        beginTransaction();
        when(challenges.findByIdForUpdate(ID)).thenThrow(new PessimisticLockingFailureException("timeout",
                new SQLException("lock timeout", "55P03")));
        assertThatThrownBy(() -> lock.acquire(ID)).isInstanceOf(ChallengeWriteContentionException.class);
        assertThat(meters.get("engine.challenge.lock.acquisition").tag("outcome", "timeout").timer().count())
                .isEqualTo(1);
        complete(TransactionSynchronization.STATUS_ROLLED_BACK);

        beginTransaction();
        doThrow(new PessimisticLockingFailureException("deadlock", new SQLException("deadlock", "40P01")))
                .when(challenges).findByIdForUpdate(ID);
        assertThatThrownBy(() -> lock.acquire(ID)).isInstanceOf(PessimisticLockingFailureException.class)
                .hasMessage("deadlock");
        assertThat(meters.get("engine.challenge.lock.acquisition").tag("outcome", "failure").timer().count())
                .isEqualTo(1);
        complete(TransactionSynchronization.STATUS_UNKNOWN);
        assertThat(meters.get("engine.challenge.write.duration").tag("outcome", "rolled_back").timer().count())
                .isEqualTo(1);
        assertThat(meters.get("engine.challenge.write.duration").tag("outcome", "unknown").timer().count())
                .isEqualTo(1);
    }

    @Test
    void constructorRejectsInvalidTimeouts() {
        assertThatThrownBy(() -> new ChallengeWriteLock(challenges, entityManager, meters, 0, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChallengeWriteLock(challenges, entityManager, meters, 1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ChallengeWriteLock(challenges, entityManager, meters,
                (long) Integer.MAX_VALUE + 1, 1)).isInstanceOf(IllegalArgumentException.class);
    }

    private static void beginTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.initSynchronization();
    }

    private static void complete(int status) {
        for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            synchronization.afterCompletion(status);
        }
        TransactionSynchronizationManager.clearSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }
}
