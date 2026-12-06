package ar.edu.utn.frc.tup.p4.clients.impl;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Mock-transport post-commit dispatcher (US-138 T07, design KD2). Hands a
 * saga delivery to the dedicated {@code sagaLoopbackExecutor}, strictly
 * after the enclosing transaction commits and never on the calling thread —
 * the mock analogue of {@code OutboxRelayJob}. Requires an active
 * transaction synchronization: a caller with no active transaction gets an
 * {@link IllegalStateException} rather than a silently-lost delivery. A
 * rollback never fires {@code afterCommit}, so the delivery is simply never
 * dispatched. {@link #dispatch} is for a message that answers no command of
 * Mercado, such as a simulated account deactivation (US-9472 T06).
 */
@Component
@ConditionalOnProperty(name = "market.messaging.transport", havingValue = "mock", matchIfMissing = true)
public class LoopbackDispatcher {

    /**
     * Executor every dispatched delivery is submitted to, never run inline.
     */
    private final TaskExecutor loopbackExecutor;

    /**
     * Builds the dispatcher with its dedicated executor.
     *
     * @param sagaLoopbackExecutor the mock-only executor bean
     */
    public LoopbackDispatcher(TaskExecutor sagaLoopbackExecutor) {
        this.loopbackExecutor = sagaLoopbackExecutor;
    }

    /**
     * Registers {@code delivery} to run after the current transaction
     * commits, on the loopback executor. Does no database or seam work
     * itself: {@code afterCommit} only submits to the executor (KD2).
     *
     * @param delivery the saga delivery to run after commit
     * @throws IllegalStateException when no transaction synchronization is
     *         currently active
     */
    public void afterCommit(Runnable delivery) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("LoopbackDispatcher.afterCommit requires an active transaction");
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                loopbackExecutor.execute(delivery);
            }
        });
    }

    /**
     * Submits {@code delivery} to the loopback executor right away, without
     * requiring a transaction: for a message that has no outbox row to wait
     * for (US-9472 T06).
     *
     * @param delivery the delivery to run off the calling thread
     */
    public void dispatch(Runnable delivery) {
        loopbackExecutor.execute(delivery);
    }
}
