package ar.edu.utn.frc.tup.p4.services;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Periodically reserves the language model criteria of due plan runs.
 *
 * <p>It is the productive caller of the component path: without it a mixed or model-only plan would
 * stay at its first model tier forever. Every pass is bounded and each run is isolated, so a refused
 * permission or a missing adapter is decided by the boundaries below and retried on the next cadence.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanComponentWorker {

    /** Smallest accepted bounded batch. */
    private static final int MINIMUM_BATCH_SIZE = 1;

    /** Bounded component reservation. */
    private final GradingPlanComponentDispatch dispatch;
    /** Maximum runs advanced per pass. */
    private final int batch;
    /** Reservation instant, so scheduling stays testable. */
    private final Clock clock;

    /**
     * Creates the scheduled adapter.
     * @param componentDispatch run component dispatcher
     * @param batchSize maximum runs per pass
     * @param timeSource application clock
     */
    public GradingPlanComponentWorker(GradingPlanComponentDispatch componentDispatch,
            @Value("${app.grading-plan.component-batch:10}") int batchSize, Clock timeSource) {
        if (batchSize < MINIMUM_BATCH_SIZE) {
            throw new IllegalArgumentException("Plan component batch size must be positive");
        }
        dispatch = componentDispatch;
        batch = batchSize;
        clock = timeSource;
    }

    /** Runs one bounded pass; a failure is logged and retried on the next cadence. */
    @Scheduled(fixedDelayString = "${app.grading-plan.component-dispatch-ms:30000}",
            initialDelayString = "${app.grading-plan.component-dispatch-initial-delay-ms:60000}")
    public void dispatchDue() {
        try {
            int reserved = dispatch.dispatch(clock.instant(), batch);
            if (reserved > 0) {
                log.info("GRADING_PLAN_COMPONENTS_RESERVED reserved={}", reserved);
            }
        } catch (RuntimeException failure) {
            log.warn("GRADING_PLAN_COMPONENT_PASS_FAILED ({})", failure.getClass().getSimpleName());
        }
    }
}
