package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.util.backoff.BackOff;
import org.springframework.util.backoff.ExponentialBackOff;

import java.sql.SQLRecoverableException;
import java.sql.SQLTransientException;
import java.util.List;

/**
 * Chooses the backoff of the {@code accounting.events} consumer for one
 * failure: exponential for a transient
 * database failure, none (so the default fixed backoff applies) for any
 * other. Static and side-effect free so each rule is testable without a
 * broker.
 *
 * <p>Transient: the cause chain (walked to depth 10) holds a
 * {@link TransientDataAccessException} (query timeout, lock acquisition and
 * other concurrency failures), {@link RecoverableDataAccessException},
 * {@link DataAccessResourceFailureException},
 * {@link CannotCreateTransactionException}, {@link SQLTransientException} or
 * {@link SQLRecoverableException}. A commit-time
 * {@code TransactionSystemException} is transient only through such a cause;
 * a bare one is not.</p>
 */
final class AccountingEventsBackOff {

    /** Most causes inspected in one chain. */
    private static final int MAX_CAUSE_DEPTH = 10;

    /** Exception types that mean "the database may answer on a retry". */
    private static final List<Class<? extends Throwable>> TRANSIENT = List.of(
            TransientDataAccessException.class, RecoverableDataAccessException.class,
            DataAccessResourceFailureException.class, CannotCreateTransactionException.class,
            SQLTransientException.class, SQLRecoverableException.class);

    /**
     * Utility class.
     */
    private AccountingEventsBackOff() {
    }

    /**
     * Selects the backoff for a failure.
     *
     * @param failure what the listener threw
     * @param retry configured exponential schedule
     * @return the exponential backoff for a transient failure, or
     *     {@code null} so the handler's default fixed backoff applies
     */
    static BackOff select(Exception failure, MessagingProperties.AccountingEventsRetry retry) {
        if (!transientFailure(failure)) {
            return null;
        }
        ExponentialBackOff backOff = new ExponentialBackOff(retry.getInitialInterval().toMillis(),
                retry.getMultiplier());
        backOff.setMaxInterval(retry.getMaxInterval().toMillis());
        backOff.setMaxElapsedTime(retry.getMaxElapsed().toMillis());
        return backOff;
    }

    /**
     * Tells whether a retry may succeed because the database may recover.
     *
     * @param failure what the listener threw
     * @return {@code true} for a transient database failure
     */
    static boolean transientFailure(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if (isTransient(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static boolean isTransient(Throwable candidate) {
        return TRANSIENT.stream().anyMatch(type -> type.isInstance(candidate));
    }
}
