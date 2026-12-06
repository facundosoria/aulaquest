package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Budget of the automatic retry of one plan inference that the model or the provider answered badly.
 *
 * <p>An inference rejected for a reason that can change between calls is sent again under a new wire
 * identity, up to {@code maxAttempts} calls in total, waiting {@code delays} between them. When the budget
 * is spent the run goes to teacher review exactly as it did before the retry existed. This is separate from
 * {@link GradingRecoveryProperties}, which governs uncertain work and never re-sends it.
 *
 * @param maxAttempts calls allowed in total, counting the first one
 * @param delays wait after the first, second, ... rejected attempt; the last value repeats past the list
 */
@ConfigurationProperties(prefix = "app.engine.grading.retry")
@SuppressWarnings("PMD.CommentSize")
public record GradingRetryProperties(
        @DefaultValue("5") int maxAttempts,
        @DefaultValue({"30s", "2m", "5m", "15m"}) List<Duration> delays) {

    /** At least the first call must be allowed. */
    private static final int MIN_ATTEMPTS = 1;

    /** Rejects a budget that could loop or schedule an immediate send. */
    public GradingRetryProperties {
        if (maxAttempts < MIN_ATTEMPTS) {
            throw new IllegalArgumentException("The grading retry maxAttempts must be at least 1");
        }
        if (delays == null || delays.isEmpty()
                || delays.stream().anyMatch(delay -> delay == null || delay.isZero() || delay.isNegative())) {
            throw new IllegalArgumentException("The grading retry delays must be positive");
        }
        delays = List.copyOf(delays);
    }

    /**
     * Tells whether another call is still inside the budget.
     * @param failedAttemptNo number of the attempt that just failed, starting at 1
     * @return true when a further attempt is allowed
     */
    public boolean canRetry(int failedAttemptNo) {
        return failedAttemptNo < maxAttempts;
    }

    /**
     * Wait before the attempt that follows a failed one.
     * @param failedAttemptNo number of the attempt that just failed, starting at 1
     * @return the configured wait, repeating the last one past the end of the list
     */
    public Duration delayAfter(int failedAttemptNo) {
        return delays.get(Math.min(Math.max(failedAttemptNo, 1), delays.size()) - 1);
    }
}
