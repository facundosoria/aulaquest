package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SlidingWindowRateLimiter;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Limits how often one session may call the batch route (ING-008), reusing the same
 * sliding-window counter as the exchange limiter. The limit is per authenticated
 * session, not per source address, because the session token is the unit the contract
 * counts; the gateway is expected to limit across instances.
 *
 * <p>The default allows a legitimate cadence of one batch per ten seconds with wide
 * headroom, so heartbeats and normal flushes are never refused.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class IngestionRateLimiter {

    /** Sliding-window counter of the sessions. */
    private final SlidingWindowRateLimiter limiter;

    /**
     * Creates the limiter.
     *
     * @param properties ingestion configuration
     * @param timeSource time source
     */
    public IngestionRateLimiter(AssessmentIngestionProperties properties, Clock timeSource) {
        this.limiter = new SlidingWindowRateLimiter(properties.rateLimit().maxRequests(),
                properties.rateLimit().window(), timeSource);
    }

    /**
     * Counts a batch of a session and refuses it when the session is over the limit.
     * A refused batch does not count, so waiting the advised time is enough.
     *
     * @param sessionId the authenticated session
     * @throws ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException
     *         when the session sent too many batches
     */
    public void acquire(String sessionId) {
        limiter.acquire(sessionId);
    }

    /** Forgets the sessions that sent no batch inside the window. */
    @Scheduled(fixedDelayString = "${app.assessment.ingestion.rate-limit.window:PT1M}")
    public void evictIdleSessions() {
        limiter.evictIdle();
    }

    /**
     * Gives how many sessions are tracked.
     *
     * @return the number of sessions with a batch inside the window, or not yet evicted
     */
    public int trackedSessions() {
        return limiter.trackedKeys();
    }
}
