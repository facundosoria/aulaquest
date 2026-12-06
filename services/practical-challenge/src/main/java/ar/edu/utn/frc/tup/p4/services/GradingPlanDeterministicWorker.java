package ar.edu.utn.frc.tup.p4.services;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Periodically advances the deterministic criteria of due plan runs.
 *
 * <p>It only dispatches work that is already allocated and frozen; language model criteria keep
 * their own permission, switch and spending boundary. An attempt without a plan pin never appears.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanDeterministicWorker {

    /** Smallest accepted bounded batch. */
    private static final int MINIMUM_BATCH_SIZE = 1;

    /** Bounded deterministic dispatch. */
    private final GradingPlanDeterministicDispatch dispatch;
    /** Maximum runs advanced per pass. */
    private final int batch;
    /** Dispatch instant, so scheduling stays testable. */
    private final Clock clock;

    /**
     * Creates the scheduled adapter.
     * @param deterministicDispatch run dispatcher
     * @param batchSize maximum runs per pass
     * @param timeSource application clock
     */
    public GradingPlanDeterministicWorker(GradingPlanDeterministicDispatch deterministicDispatch,
            @Value("${app.grading-plan.dispatch-batch:10}") int batchSize, Clock timeSource) {
        if (batchSize < MINIMUM_BATCH_SIZE) {
            throw new IllegalArgumentException("Plan dispatch batch size must be positive");
        }
        dispatch = deterministicDispatch;
        batch = batchSize;
        clock = timeSource;
    }

    /** Runs one bounded pass; a failure is logged and retried on the next cadence. */
    @Scheduled(fixedDelayString = "${app.grading-plan.dispatch-ms:30000}",
            initialDelayString = "${app.grading-plan.dispatch-initial-delay-ms:45000}")
    public void dispatchDue() {
        try {
            dispatch.dispatch(clock.instant(), batch);
        } catch (RuntimeException failure) {
            log.warn("GRADING_PLAN_DISPATCH_PASS_FAILED ({})", failure.getClass().getSimpleName());
        }
    }
}
