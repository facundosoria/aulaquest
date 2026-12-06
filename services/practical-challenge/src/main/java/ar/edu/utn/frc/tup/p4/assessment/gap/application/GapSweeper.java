package ar.edu.utn.frc.tup.p4.assessment.gap.application;

import java.time.Clock;

import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapSourcePort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SessionWatch;

/**
 * Periodic gap detection over the active sessions (ING-006). It only reads sessions and events and
 * only appends gap rows, so a run is idempotent and two instances running at once do no harm.
 *
 * <p>The V16 tables exist only where Flyway runs, so the job is registered by default only when
 * {@code spring.flyway.enabled} is true; {@code app.assessment.gap.sweep-enabled} overrides it.
 * The first run waits {@code app.assessment.gap.initial-delay}, which falls back to the session
 * sweep delay, and the next ones every {@code app.assessment.gap.sweep-interval} (PT30S).
 */
@Slf4j
@Component
@ConditionalOnExpression("${app.assessment.gap.sweep-enabled:${spring.flyway.enabled:false}}")
@SuppressWarnings("PMD.CommentSize")
public class GapSweeper {

    /** Read-only sessions. */
    private final GapSourcePort source;

    /** Detection and recording of the gaps of one session. */
    private final GapDetectionService detection;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the sweeper.
     *
     * @param gapSource read-only sessions
     * @param gapDetection detection and recording of the gaps of one session
     * @param timeSource time source
     */
    public GapSweeper(GapSourcePort gapSource, GapDetectionService gapDetection, Clock timeSource) {
        this.source = gapSource;
        this.detection = gapDetection;
        this.clock = timeSource;
    }

    /** Records the new gaps of every active session; one failing session never stops the others. */
    @Scheduled(initialDelayString = "${app.assessment.gap.initial-delay:${app.assessment.sweep.initial-delay:PT10S}}",
            fixedDelayString = "${app.assessment.gap.sweep-interval:PT30S}")
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void sweepGaps() {
        for (SessionWatch session : source.activeSessions()) {
            try {
                int recorded = detection.detect(session, clock.instant());
                if (recorded > 0) {
                    log.info("Session {} has {} new unexplained gap(s)", session.sessionId(), recorded);
                }
            } catch (RuntimeException failure) {
                log.error("Gaps of session {} could not be checked: {}", session.sessionId(),
                        failure.getClass().getSimpleName());
            }
        }
    }
}
