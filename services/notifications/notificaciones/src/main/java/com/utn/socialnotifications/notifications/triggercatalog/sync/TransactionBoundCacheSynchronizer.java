package com.utn.socialnotifications.notifications.triggercatalog.sync;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Transaction-bound synchronizer that defers cache refresh until commit.
 *
 * <p>Inside an active transaction the task is registered as a commit
 * synchronization and runs after commit only. Outside a transaction it runs
 * immediately. Both paths are fail-open: a task failure is logged and
 * swallowed, and a registration failure falls back to immediate execution.
 */
@Service
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class TransactionBoundCacheSynchronizer implements CacheSynchronizer {

    /** Logger for swallowed synchronization failures, kept at WARN. */
    private static final Logger LOG = LoggerFactory.getLogger(TransactionBoundCacheSynchronizer.class);

    /**
     * Registers the task as an after-commit synchronization, or runs it now.
     *
     * @param task refresh work to execute after commit, or immediately outside a
     *             transaction.
     */
    @Override
    public void afterCommit(final Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            try {
                TransactionSynchronizationManager.registerSynchronization(new AfterCommit(task));
                return;
            } catch (IllegalStateException registrationFailure) {
                LOG.warn("Cannot register after-commit cache refresh; running immediately instead.",
                        registrationFailure);
            }
        }
        runSafely(task);
    }

    /**
     * Runs the task swallowing any failure, honoring the fail-open contract.
     *
     * @param task refresh work to execute.
     */
    private void runSafely(final Runnable task) {
        try {
            task.run();
        } catch (RuntimeException failure) {
            LOG.warn("Cache refresh task failed; the catalog cache may be stale.", failure);
        }
    }

    /** Transaction callback that runs the refresh task once, after commit. */
    private static final class AfterCommit implements TransactionSynchronization {

        /** Refresh work executed after the transaction commits. */
        private final Runnable task;

        /**
         * Creates the callback.
         *
         * @param refreshTask work to run after commit.
         */
        private AfterCommit(final Runnable refreshTask) {
            this.task = refreshTask;
        }

        /**
         * Runs the refresh task, swallowing any failure so the commit is not
         * aborted by cache concerns.
         */
        @Override
        public void afterCommit() {
            try {
                task.run();
            } catch (RuntimeException failure) {
                LOG.warn("Cache refresh after commit failed; the catalog cache may be stale.", failure);
            }
        }
    }
}
