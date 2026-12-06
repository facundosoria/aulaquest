package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Limits how often one source may ask for a launch script, with a sliding window kept in memory. It is
 * separate from the limiter of the exchange route so that serving scripts never uses up the exchange budget
 * of a student (and the other way round). The count lives in one instance; the gateway is expected to limit
 * across instances.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class LaunchScriptRateLimiter {

    /** Sliding-window counter of the sources. */
    private final SlidingWindowRateLimiter limiter;

    /**
     * Creates the limiter.
     * @param properties settings of the launch script routes
     * @param timeSource time source
     */
    public LaunchScriptRateLimiter(LaunchScriptProperties properties, Clock timeSource) {
        this.limiter = new SlidingWindowRateLimiter(properties.rateLimit().maxRequests(),
                properties.rateLimit().window(), timeSource);
    }

    /**
     * Counts a request of a source and refuses it when the source is over the limit.
     * @param source the source, normally its IP address
     * @throws ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException
     *         when the source made too many requests
     */
    public void acquire(String source) {
        limiter.acquire(source);
    }

    /** Forgets the sources that made no request inside the window. */
    @Scheduled(fixedDelayString = "${app.assessment.launch-script.rate-limit.window:PT1M}")
    public void evictIdleSources() {
        limiter.evictIdle();
    }
}
