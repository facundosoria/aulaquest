package ar.edu.utn.frc.tup.p4.engine.sweeper;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Configuration of the sweeper that retries the corrections still waiting
 * for the sandbox, under {@code app.engine.sweeper}.
 *
 * <p>The pause before each retry grows: the first one waits {@code min-age}, and every next one
 * waits {@code retry-backoff-multiplier} times the previous pause, up to {@code max-retry-interval}.
 * With the defaults (2 minutes, x2, capped at 15) the eleven retries are due at 2, 6, 14, 29, 44, 59, 74,
 * 89, 104, 119 and 134 minutes, so a sandbox that is down for two hours is still reached when it
 * comes back. {@code max-age} stays the final cut, whatever the retries. A multiplier of {@code 1}
 * with the cap equal to {@code min-age} spaces the retries evenly, as the sweeper did before.
 */
@Getter
@Setter
@NoArgsConstructor
@ConfigurationProperties(prefix = "app.engine.sweeper")
@SuppressWarnings("PMD.CommentSize")
public class EngineSweeperProperties {

    /**
     * Default pause between two sweeps, in milliseconds.
     */
    private static final long DEFAULT_INTERVAL_MS = 60_000;

    /**
     * Default number of corrections handled per sweep.
     */
    private static final int DEFAULT_BATCH_SIZE = 50;

    /**
     * Default number of retries before a correction is given up.
     */
    private static final int DEFAULT_MAX_RETRIES = 11;

    /**
     * Default minutes a correction waits before the sweeper first looks at it.
     */
    private static final long DEFAULT_MIN_AGE_MINUTES = 2;

    /**
     * Default minutes after which a correction is given up whatever its retries.
     */
    private static final long DEFAULT_MAX_AGE_MINUTES = 180;

    /**
     * Default factor each pause between retries grows by.
     */
    private static final double DEFAULT_RETRY_BACKOFF_MULTIPLIER = 2.0;

    /**
     * Default minutes the pause between two retries can grow to.
     */
    private static final long DEFAULT_MAX_RETRY_INTERVAL_MINUTES = 15;

    /**
     * Pause between the end of a sweep and the start of the next, in milliseconds.
     */
    private long intervalMs = DEFAULT_INTERVAL_MS;

    /**
     * How many corrections a sweep handles at most.
     */
    private int batchSize = DEFAULT_BATCH_SIZE;

    /**
     * How many times a solution is handed to the sandbox again before the
     * correction is given up.
     */
    private int maxRetries = DEFAULT_MAX_RETRIES;

    /**
     * How long a correction has to be partial before the sweeper looks at it, and the pause
     * before the first retry. Each next pause is {@link #retryBackoffMultiplier} times the
     * previous one, up to {@link #maxRetryInterval}, so the sandbox is not hammered.
     */
    private Duration minAge = Duration.ofMinutes(DEFAULT_MIN_AGE_MINUTES);

    /**
     * How long a correction can stay partial before it is given up, however
     * few retries it has had (for example, a run that stays running). It counts from the
     * creation of the correction, or from the last time a teacher requeued it.
     */
    private Duration maxAge = Duration.ofMinutes(DEFAULT_MAX_AGE_MINUTES);

    /**
     * Factor each pause between retries grows by. {@code 1} keeps every pause equal to
     * {@link #minAge}; a value below {@code 1} is treated as {@code 1}.
     */
    private double retryBackoffMultiplier = DEFAULT_RETRY_BACKOFF_MULTIPLIER;

    /**
     * The longest pause between two retries. A value shorter than {@link #minAge} is treated as
     * {@link #minAge}.
     */
    private Duration maxRetryInterval = Duration.ofMinutes(DEFAULT_MAX_RETRY_INTERVAL_MINUTES);

    /**
     * How long after the start of its round in the queue the next retry of a correction is due:
     * the sum of the pauses before the first retry up to the one after {@code retryCount} retries.
     * It is what the sweeper compares the age of a correction with.
     * @param retryCount how many retries the correction already had
     * @return the age from which the next retry (or the give-up, if they are exhausted) is due
     */
    public Duration retryDueAfter(int retryCount) {
        Duration due = Duration.ZERO;
        for (int retry = 0; retry <= retryCount; retry++) {
            due = due.plus(pauseBeforeRetry(retry));
        }
        return due;
    }

    /**
     * The pause before a retry: {@link #minAge} grown by the multiplier once per earlier retry,
     * and never longer than the cap.
     * @param retry the zero-based index of the retry
     * @return the pause between the previous retry (or the start) and this one
     */
    private Duration pauseBeforeRetry(int retry) {
        Duration cap = maxRetryInterval.compareTo(minAge) < 0 ? minAge : maxRetryInterval;
        double grown = minAge.toMillis() * Math.pow(Math.max(1.0, retryBackoffMultiplier), retry);
        return grown >= cap.toMillis() ? cap : Duration.ofMillis((long) grown);
    }
}
