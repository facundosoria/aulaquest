package ar.edu.utn.frc.tup.p4.services;

/**
 * Lock that lets one outbox relay run execute at a time across every instance
 * sharing the database (Task #14249). On PostgreSQL it is an advisory lock; on
 * any other database it lets every run through, and the exclusion within the
 * instance comes from {@code CoalescingOutboxRelayRunner}.
 */
public interface OutboxRelayClusterLock {

    /**
     * Lock for databases without advisory locks, such as H2 (design KD4):
     * every run proceeds, and exclusion stays within the instance.
     */
    OutboxRelayClusterLock PASS_THROUGH = run -> {
        run.run();
        return true;
    };

    /**
     * Runs {@code run} only if this instance gets the lock, and releases the
     * lock afterwards, also when {@code run} throws. Never waits for the lock.
     *
     * @param run the relay run
     * @return {@code true} when {@code run} executed, {@code false} when the
     *     lock was held by another instance and nothing ran
     * @throws IllegalStateException when the lock cannot be tried, for example
     *     because the database is unreachable
     */
    boolean runExclusively(Runnable run);
}
