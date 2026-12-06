package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Serializes the writes of one attempt so two commits cannot race the
 * provider. The lock comes from a fixed size array indexed by the hash of
 * the attempt key: a map would grow one entry per attempt forever, while
 * the fixed array has bounded memory and nothing per key to leak.
 *
 * <p>The lock is taken with a bounded wait ({@code app.git.lock-timeout-ms}).
 * A caller that cannot enter inside that window fails with the module conflict
 * exception, which the web layer maps to a {@code 409}, instead of waiting
 * forever behind a slow write. The same budget bounds the retry waiting of the
 * service, so the lock is never held for longer than the configured window.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class WorkspaceAttemptGuard {

    /**
     * Guard logger, used to report a wait and a lock timeout.
     */
    private static final Logger LOG = LoggerFactory.getLogger(WorkspaceAttemptGuard.class);

    /**
     * Number of lock stripes in the fixed array.
     */
    private static final int DEFAULT_STRIPES = 64;

    /**
     * Fixed array of locks, indexed by the hash of the attempt key.
     */
    private final ReentrantLock[] locks;

    /**
     * Bounded wait, in milliseconds, before a lock acquisition is a conflict.
     */
    private final long lockTimeoutMs;

    /**
     * Creates the guard with the configured stripes and bounded wait.
     * @param properties the module properties that carry the lock timeout
     */
    @Autowired
    public WorkspaceAttemptGuard(WorkspaceGitProperties properties) {
        this(DEFAULT_STRIPES, properties.getLockTimeoutMs());
    }

    /**
     * Creates the guard with explicit stripes and bounded wait, so tests can
     * force or avoid collisions and drive the timeout deterministically.
     * @param stripes the number of lock stripes, greater than zero
     * @param timeoutMs the bounded wait of the acquisition, in milliseconds
     */
    WorkspaceAttemptGuard(int stripes, long timeoutMs) {
        this.locks = new ReentrantLock[stripes];
        for (int index = 0; index < stripes; index++) {
            this.locks[index] = new ReentrantLock();
        }
        this.lockTimeoutMs = timeoutMs;
    }

    /**
     * Runs the given action while holding the lock of the attempt key, so
     * every write of the same attempt is serialized.
     * @param attemptKey the attempt key whose lock is taken
     * @param action the action to run while holding the lock
     * @param <T> the type produced by the action
     * @return the value produced by the action
     * @throws RepositoryConflictException when the lock is not acquired in time
     */
    public <T> T runWithLock(String attemptKey, Supplier<T> action) {
        Objects.requireNonNull(attemptKey, "attemptKey is required");
        Objects.requireNonNull(action, "action is required");
        ReentrantLock lock = lockFor(attemptKey);
        acquire(lock, attemptKey);
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Acquires the lock with the bounded wait, reporting the wait and the
     * timeout. The lock is not taken forever: a caller that times out fails
     * fast as a conflict.
     * @param lock the lock of the attempt key
     * @param attemptKey the attempt key, for the diagnostic message
     */
    private void acquire(ReentrantLock lock, String attemptKey) {
        if (lock.isLocked()) {
            LOG.info("The attempt lock of {} is held; waiting up to {} ms", attemptKey, lockTimeoutMs);
        }
        boolean acquired;
        try {
            acquired = lock.tryLock(lockTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            throw new WorkspaceException("The attempt lock acquisition was interrupted", interruption);
        }
        if (!acquired) {
            LOG.warn("The attempt lock of {} was not acquired within {} ms", attemptKey, lockTimeoutMs);
            throw new RepositoryConflictException(
                    "The attempt " + attemptKey + " is locked by another write");
        }
    }

    /**
     * Resolves the lock of an attempt key by hashing it into the array.
     * @param attemptKey the attempt key
     * @return the lock of that key
     */
    private ReentrantLock lockFor(String attemptKey) {
        int index = Math.floorMod(attemptKey.hashCode(), locks.length);
        return locks[index];
    }
}
