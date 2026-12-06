package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Limits how many FAILED exchanges one source may make (SES-002), with a sliding window,
 * so a brute force of the pairing code is slowed down. Every request is counted when it
 * arrives, so parallel guesses cannot slip past the limit, and a successful exchange is
 * given back ({@link #release}): many students behind one address (a lab behind NAT)
 * pairing with valid codes never spend the allowance of each other (S3-HU16).
 *
 * <p>Where the shared state is on ({@link SharedSessionState}) the count lives in
 * PostgreSQL and every replica counts the same requests of a source (S3-HU16), so N
 * replicas do not multiply the limit by N. Otherwise it lives in this instance, with
 * bounded memory: an idle source is forgotten, and once too many sources are tracked
 * the new ones share one bucket instead of growing the map.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class SourceRateLimiter {

    /** Sources tracked at most in memory; further ones share the overflow bucket. */
    static final int MAX_SOURCES = SlidingWindowRateLimiter.MAX_SOURCES;

    /** Bucket of the exchange in the shared table of the rate limits. */
    static final String BUCKET = "session-exchange";

    /** Sliding-window counter of the sources. */
    private final SlidingWindowCounter limiter;

    /**
     * Creates the limiter in the memory of this instance.
     * @param assessmentProperties module configuration
     * @param timeSource time source
     */
    public SourceRateLimiter(AssessmentProperties assessmentProperties, Clock timeSource) {
        this(assessmentProperties, new InMemorySlidingWindowCounterFactory(timeSource));
    }

    /**
     * Creates the limiter with the counter the deployment chose.
     * @param assessmentProperties module configuration
     * @param counters creates the counter, in memory or shared by every replica
     */
    @Autowired
    public SourceRateLimiter(AssessmentProperties assessmentProperties, SlidingWindowCounterFactory counters) {
        this.limiter = counters.create(BUCKET,
                assessmentProperties.session().rateLimit().maxRequests(),
                assessmentProperties.session().rateLimit().window());
    }

    /**
     * Counts a request of a source and refuses it when the source is over the limit.
     * A refused request does not count, so waiting the advised time is enough.
     * @param source the source, normally its IP address
     * @throws ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException
     *         when the source made too many requests
     */
    public void acquire(String source) {
        limiter.acquire(source);
    }

    /**
     * Gives back the request of a source whose exchange succeeded: only failed exchanges
     * spend the allowance.
     * @param source the source, normally its IP address
     */
    public void release(String source) {
        limiter.release(source);
    }

    /** Forgets the sources that made no request inside the window. */
    @Scheduled(fixedDelayString = "${app.assessment.session.rate-limit.window:PT1M}")
    public void evictIdleSources() {
        limiter.evictIdle();
    }

    /**
     * Gives how many sources are tracked.
     * @return the number of sources with a request inside the window, or not yet evicted
     */
    public int trackedSources() {
        return limiter.trackedKeys();
    }
}
