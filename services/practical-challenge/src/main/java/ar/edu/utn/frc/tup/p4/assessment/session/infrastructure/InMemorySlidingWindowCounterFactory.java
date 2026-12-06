package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * Creates counters kept in the memory of this instance: the factory of a single instance, used
 * where the shared state is off ({@link SharedSessionState}).
 */
@Component
@ConditionalOnExpression(SharedSessionState.DISABLED)
@SuppressWarnings("PMD.CommentSize")
public class InMemorySlidingWindowCounterFactory implements SlidingWindowCounterFactory {

    /** Time source of the counters. */
    private final Clock clock;

    /**
     * Creates the factory.
     * @param timeSource time source of the counters
     */
    public InMemorySlidingWindowCounterFactory(Clock timeSource) {
        this.clock = timeSource;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public SlidingWindowCounter create(String bucket, int maxRequests, Duration window) {
        return new SlidingWindowRateLimiter(maxRequests, window, clock);
    }
}
