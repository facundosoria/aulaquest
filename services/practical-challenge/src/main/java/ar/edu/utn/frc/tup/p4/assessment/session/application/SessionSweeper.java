package ar.edu.utn.frc.tup.p4.assessment.session.application;

import lombok.extern.slf4j.Slf4j;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

/**
 * The periodic jobs of the sessions. Each session is handled in its own
 * transaction with its row locked and re-checked, so a run is idempotent and two
 * instances running at once do no harm.
 */
@Slf4j
@Component
public class SessionSweeper {

    /** Connection state. */
    private final SessionLivenessService liveness;

    /** Ending of the sessions whose time is over. */
    private final SessionCloseService closure;

    /** Time source. */
    private final Clock clock;

    /** Counters of the sessions. */
    private final SessionMetrics metrics;

    /**
     * Creates the sweeper.
     * @param livenessService connection state
     * @param closeService ending of the sessions whose time is over
     * @param timeSource time source
     * @param sessionMetrics counters of the sessions
     */
    public SessionSweeper(SessionLivenessService livenessService, SessionCloseService closeService,
            Clock timeSource, SessionMetrics sessionMetrics) {
        this.liveness = livenessService;
        this.closure = closeService;
        this.clock = timeSource;
        this.metrics = sessionMetrics;
    }

    /** Marks offline the sessions that missed three heartbeat intervals. */
    @Scheduled(initialDelayString = "${app.assessment.sweep.initial-delay:PT10S}",
            fixedDelayString = "${app.assessment.sweep.liveness-interval:PT10S}")
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void sweepLiveness() {
        for (UUID sessionId : liveness.silentSessionIds(clock.instant())) {
            try {
                liveness.markOfflineIfSilent(sessionId, clock.instant());
            } catch (RuntimeException failure) {
                metrics.sweepFailed("liveness");
                log.error("Session {} could not be marked offline: {}", sessionId,
                        failure.getClass().getSimpleName());
            }
        }
    }

    /** Ends the sessions whose grace is over and expires old tokens. */
    @Scheduled(initialDelayString = "${app.assessment.sweep.initial-delay:PT10S}",
            fixedDelayString = "${app.assessment.sweep.close-interval:PT30S}")
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void sweepClosures() {
        for (UUID sessionId : closure.activeSessionIds()) {
            try {
                closure.endIfDue(sessionId, clock.instant());
            } catch (RuntimeException failure) {
                metrics.sweepFailed("closure");
                log.error("Session {} could not be ended: {}", sessionId, failure.getClass().getSimpleName());
            }
        }
    }
}
