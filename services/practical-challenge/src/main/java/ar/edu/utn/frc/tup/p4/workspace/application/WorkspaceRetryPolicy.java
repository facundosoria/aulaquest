package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderRateLimitException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Runs a provider call with the retry policy of the workspace module,
 * retrying only transient failures: a rate limit (honouring its retry-after
 * hint) and a server error or timeout. A client error is not retried.
 *
 * <p>Waits grow exponentially at 500, 1000 and 2000 milliseconds plus a
 * small jitter, bounded by {@code app.git.max-retries}. The whole retry
 * waiting is additionally capped by {@code app.git.lock-timeout-ms}: because
 * the retries run while the caller holds the attempt lock, the sleep is never
 * allowed to exceed that budget, so the lock is not held past the configured
 * window. The exponential cap is preferred over releasing the lock between
 * attempts because it keeps a single attempt's retry sequence atomic: a save
 * cannot interleave with another write of the same attempt.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class WorkspaceRetryPolicy {

    /**
     * Retry policy logger.
     */
    private static final Logger LOG = LoggerFactory.getLogger(WorkspaceRetryPolicy.class);

    /**
     * Base delay of the exponential backoff, in milliseconds.
     */
    private static final long BASE_DELAY_MS = 500L;

    /**
     * Maximum shift applied to the base delay, so the backoff never exceeds
     * 2000 milliseconds no matter how many retries are configured.
     */
    private static final int MAX_BACKOFF_SHIFT = 2;

    /**
     * Upper bound of the random jitter added to each wait, in milliseconds.
     */
    private static final long MAX_JITTER_MS = 100L;

    /**
     * Milliseconds in one second, used to turn the retry-after hint into a wait.
     */
    private static final long MILLIS_PER_SECOND = 1000L;

    /**
     * Default sleeper, backed by the current thread.
     */
    private static final LongConsumer DEFAULT_SLEEPER = millis -> {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            throw new WorkspaceException("The retry wait was interrupted", interruption);
        }
    };

    /**
     * Maximum number of retries after the first attempt.
     */
    private final int maxRetries;

    /**
     * Total waiting budget of a single {@link #execute(Supplier)} call, in
     * milliseconds. A retry never sleeps past it.
     */
    private final long maxTotalWaitMs;

    /**
     * Wait implementation, injected so tests do not sleep for real.
     */
    private final LongConsumer sleeper;

    /**
     * Source of the jitter added to each wait, injected so tests are
     * deterministic.
     */
    private final LongSupplier jitterMillis;

    /**
     * Creates the policy with the configured retry bound and waiting budget.
     * @param properties the module properties that carry both settings
     */
    @Autowired
    public WorkspaceRetryPolicy(WorkspaceGitProperties properties) {
        this(properties.getMaxRetries(), properties.getLockTimeoutMs(), DEFAULT_SLEEPER,
                () -> ThreadLocalRandom.current().nextLong(MAX_JITTER_MS + 1));
    }

    /**
     * Creates the policy with an explicit retry bound and wait behaviour and an
     * unbounded waiting budget. Kept for the tests that do not exercise the cap.
     * @param retryLimit the maximum number of retries after the first attempt
     * @param wait the wait implementation
     * @param jitterSource the source of the jitter added to each wait
     */
    WorkspaceRetryPolicy(int retryLimit, LongConsumer wait, LongSupplier jitterSource) {
        this(retryLimit, Long.MAX_VALUE, wait, jitterSource);
    }

    /**
     * Creates the policy with an explicit retry bound, waiting budget and wait
     * behaviour.
     * @param retryLimit the maximum number of retries after the first attempt
     * @param maxTotalWait the total waiting budget of one execution, in milliseconds
     * @param wait the wait implementation
     * @param jitterSource the source of the jitter added to each wait
     */
    WorkspaceRetryPolicy(int retryLimit, long maxTotalWait, LongConsumer wait, LongSupplier jitterSource) {
        this.maxRetries = retryLimit;
        this.maxTotalWaitMs = maxTotalWait;
        this.sleeper = wait;
        this.jitterMillis = jitterSource;
    }

    /**
     * Runs the action, retrying it while it fails with a transient provider
     * failure and the retry bound has not been reached.
     * @param action the provider call to run
     * @param <T> the type produced by the action
     * @return the value produced by the action
     */
    public <T> T execute(Supplier<T> action) {
        int attempt = 0;
        long waited = 0L;
        while (true) {
            try {
                return action.get();
            } catch (ProviderRateLimitException | ProviderTransientException failure) {
                if (attempt >= maxRetries) {
                    throw failure;
                }
                long remaining = maxTotalWaitMs - waited;
                if (remaining <= 0) {
                    LOG.warn("Not retrying the provider call: the {} ms wait budget is exhausted", maxTotalWaitMs);
                    throw failure;
                }
                long delay = Math.min(delayMillis(failure, attempt), remaining);
                LOG.warn("Retrying the provider call after {} ms (retry {}/{}): {}", delay, attempt + 1,
                        maxRetries, failure.getMessage());
                sleeper.accept(delay);
                waited += delay;
                attempt++;
            }
        }
    }

    /**
     * Computes the wait before the next attempt: the retry-after hint of a
     * rate limit when present, otherwise the exponential backoff, plus jitter.
     * @param failure the transient failure that triggered the retry
     * @param attempt the zero-based number of retries already done
     * @return the wait before the next attempt, in milliseconds
     */
    private long delayMillis(WorkspaceException failure, int attempt) {
        long base;
        if (failure instanceof ProviderRateLimitException rateLimit && rateLimit.getRetryAfterSeconds() > 0) {
            base = rateLimit.getRetryAfterSeconds() * MILLIS_PER_SECOND;
        } else {
            base = BASE_DELAY_MS << Math.min(attempt, MAX_BACKOFF_SHIFT);
        }
        return base + jitterMillis.getAsLong();
    }
}
