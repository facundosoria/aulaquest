package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import java.time.Duration;

/**
 * Creates the sliding-window counters of the rate limits, in memory or shared by every replica
 * depending on {@link SharedSessionState}, so a limiter does not need to know where it counts.
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface SlidingWindowCounterFactory {

    /**
     * Creates a counter.
     * @param bucket which limit the counter keeps, at most 32 characters
     * @param maxRequests requests one key may make inside the window
     * @param window length of the window
     * @return the counter
     */
    SlidingWindowCounter create(String bucket, int maxRequests, Duration window);
}
