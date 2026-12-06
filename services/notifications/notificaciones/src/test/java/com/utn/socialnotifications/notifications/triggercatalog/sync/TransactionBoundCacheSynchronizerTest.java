package com.utn.socialnotifications.notifications.triggercatalog.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class TransactionBoundCacheSynchronizerTest {

    private CacheSynchronizer synchronizer;

    @BeforeEach
    void setUp() {
        synchronizer = new TransactionBoundCacheSynchronizer();
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void insideActiveTransactionRegistersAsAfterCommitNotImmediately() {
        TransactionSynchronizationManager.initSynchronization();
        AtomicBoolean executed = new AtomicBoolean();

        synchronizer.afterCommit(() -> executed.set(true));

        assertFalse(executed.get(), "the task must not run while the transaction is still open");
        assertEquals(1, TransactionSynchronizationManager.getSynchronizations().size(),
                "the task must be registered as a commit synchronization");
        assertTrue(TransactionSynchronizationManager.getSynchronizations().get(0)
                        instanceof TransactionSynchronization,
                "the registration must be a real transaction synchronization");
    }

    @Test
    void simulatedCommitExecutesRegisteredTask() {
        TransactionSynchronizationManager.initSynchronization();
        AtomicInteger executions = new AtomicInteger();

        synchronizer.afterCommit(executions::incrementAndGet);
        // Simulate the commit phase: the transaction manager fires afterCommit on each
        // registered synchronization. The static manager exposes no public trigger, so
        // the test invokes the callback directly, like AbstractPlatformTransactionManager does.
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(TransactionSynchronization::afterCommit);

        assertEquals(1, executions.get(), "the task must run exactly once after commit");
    }

    @Test
    void outsideTransactionExecutesImmediately() {
        assertFalse(TransactionSynchronizationManager.isSynchronizationActive(),
                "the test must start outside any transaction");
        AtomicBoolean executed = new AtomicBoolean();

        synchronizer.afterCommit(() -> executed.set(true));

        assertTrue(executed.get(), "outside a transaction the task must run immediately");
    }

    @Test
    void failingTaskOutsideTransactionDoesNotPropagate() {
        synchronizer.afterCommit(() -> {
            throw new IllegalStateException("cache refresh failed");
        });
        assertFalse(TransactionSynchronizationManager.isSynchronizationActive());
    }

    @Test
    void failingTaskOnSimulatedCommitDoesNotPropagate() {
        TransactionSynchronizationManager.initSynchronization();
        synchronizer.afterCommit(() -> {
            throw new IllegalStateException("cache refresh failed");
        });

        TransactionSynchronizationManager.getSynchronizations()
                .forEach(TransactionSynchronization::afterCommit);

        assertTrue(true, "a failing refresh must never escape the synchronization callback");
    }
}
