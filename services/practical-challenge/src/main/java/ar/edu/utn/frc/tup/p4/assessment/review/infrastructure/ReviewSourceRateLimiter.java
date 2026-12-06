package ar.edu.utn.frc.tup.p4.assessment.review.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SlidingWindowCounter;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SlidingWindowCounterFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Limits the FAILED review-code exchanges of one source. It keeps its own bucket, separate from the
 * student pairing exchange: a lab behind one NAT address can exhaust one limit without the other,
 * so a teacher retrying a review never answers 429 to the students pairing in the same room.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ReviewSourceRateLimiter {

    /** Bucket of the review exchange in the shared table of the rate limits. */
    static final String BUCKET = "review-exchange";

    /** Sliding-window counter of the review exchanges. */
    private final SlidingWindowCounter limiter;

    /**
     * Creates the limiter with the counter the deployment chose.
     * @param properties module configuration
     * @param counters creates the counter, in memory or shared by every replica
     */
    @Autowired
    public ReviewSourceRateLimiter(AssessmentProperties properties, SlidingWindowCounterFactory counters) {
        this.limiter = counters.create(BUCKET,
                properties.session().rateLimit().maxRequests(),
                properties.session().rateLimit().window());
    }

    /**
     * Counts a review exchange of a source and refuses it when the source is over the limit.
     * @param source the source, normally its IP address
     */
    public void acquire(String source) {
        limiter.acquire(source);
    }

    /**
     * Gives back the request of a source whose exchange succeeded.
     * @param source the source, normally its IP address
     */
    public void release(String source) {
        limiter.release(source);
    }

    /** Forgets the sources that made no review exchange inside the window. */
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
