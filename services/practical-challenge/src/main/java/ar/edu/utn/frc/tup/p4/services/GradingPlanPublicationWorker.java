package ar.edu.utn.frc.tup.p4.services;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Periodically publishes the plan runs whose criteria are already accepted.
 *
 * <p>Only the cadence is configurable, with a default: there is no on/off switch, and a run that is
 * not ready is never published by this job. A plan attempt that never reached a complete result does
 * not appear here.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanPublicationWorker {

    /** Smallest accepted bounded batch. */
    private static final int MINIMUM_BATCH_SIZE = 1;

    /** Bounded publication. */
    private final GradingPlanPublicationDispatch dispatch;
    /** Maximum runs published per pass. */
    private final int batch;
    /** Publication instant, so scheduling stays testable. */
    private final Clock clock;

    /**
     * Creates the scheduled adapter.
     * @param publicationDispatch ready-run publisher
     * @param batchSize maximum runs per pass
     * @param timeSource application clock
     */
    public GradingPlanPublicationWorker(GradingPlanPublicationDispatch publicationDispatch,
            @Value("${app.grading-plan.publication-batch:10}") int batchSize, Clock timeSource) {
        if (batchSize < MINIMUM_BATCH_SIZE) {
            throw new IllegalArgumentException("Plan publication batch size must be positive");
        }
        dispatch = publicationDispatch;
        batch = batchSize;
        clock = timeSource;
    }

    /** Runs one bounded pass; a failure is logged and retried on the next cadence. */
    @Scheduled(fixedDelayString = "${app.grading-plan.publication-ms:30000}",
            initialDelayString = "${app.grading-plan.publication-initial-delay-ms:60000}")
    public void publishReady() {
        try {
            dispatch.dispatch(clock.instant(), batch);
        } catch (RuntimeException failure) {
            log.warn("GRADING_PLAN_PUBLICATION_PASS_FAILED ({})", failure.getClass().getSimpleName());
        }
    }
}
