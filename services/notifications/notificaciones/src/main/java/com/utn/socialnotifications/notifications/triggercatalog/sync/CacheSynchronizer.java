package com.utn.socialnotifications.notifications.triggercatalog.sync;

/**
 * Runs cache-refresh work on a safe boundary relative to the transaction.
 *
 * <p>Implementations decide when the task executes: after the current
 * transaction commits, or immediately when no transaction is active. The
 * contract is fail-open: a failing task must never propagate to the caller.
 */
public interface CacheSynchronizer {

    /**
     * Schedules the task after the ambient transaction commits, or runs it
     * immediately when no transaction is active.
     *
     * @param task refresh work to execute; must never throw out of this method.
     */
    void afterCommit(Runnable task);
}
