package com.utn.socialnotifications.bienestar.job;

import com.utn.socialnotifications.bienestar.model.WellbeingRecalculation;
import com.utn.socialnotifications.bienestar.service.WellbeingCalculationService;
import com.utn.socialnotifications.bienestar.service.WellbeingRecalculationService;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Drains the deferred recalculation queue.
 *
 * <p>The queue groups bursts of events, so this job is the only place that calculates outside the
 * bulk schedules. A pair that fails goes back to the queue with a delay instead of spinning, and
 * the calculation itself is idempotent, so a repeated pass changes nothing.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class WellbeingRecalculationDispatcherJob {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingRecalculationDispatcherJob.class);

    /** Queue. */
    private final WellbeingRecalculationService recalculationService;

    /** End-to-end calculation. */
    private final WellbeingCalculationService calculationService;

    /** Batch size of every pass. */
    private final int batchSize;

    /**
     * Creates the job.
     *
     * @param recalculations queue.
     * @param calculations end-to-end calculation.
     * @param dispatchBatchSize batch size of every pass.
     */
    public WellbeingRecalculationDispatcherJob(final WellbeingRecalculationService recalculations,
                                               final WellbeingCalculationService calculations,
                                               @Value("${app.bienestar.dispatch-batch-size:100}")
                                               final int dispatchBatchSize) {
        this.recalculationService = recalculations;
        this.calculationService = calculations;
        this.batchSize = dispatchBatchSize;
    }

    /**
     * Processes the due pairs of the queue.
     */
    @Scheduled(fixedDelayString = "${app.bienestar.dispatch-interval-ms:5000}")
    public void dispatchDue() {
        final List<WellbeingRecalculation> due = recalculationService.claimDue(batchSize);
        for (final WellbeingRecalculation pending : due) {
            try {
                calculationService.recalculate(pending.getStudentId(), pending.getCourseId());
            } catch (RuntimeException failure) {
                LOGGER.error("Recalculation failed for student {} in course {}; retrying later",
                        pending.getStudentId(), pending.getCourseId(), failure);
                try {
                    recalculationService.retryLater(pending.getStudentId(), pending.getCourseId());
                } catch (RuntimeException retryFailure) {
                    LOGGER.error("retryLater failed for student {} in course {}; "
                                    + "pair will be retried via its current queue row or on the next signal",
                            pending.getStudentId(), pending.getCourseId(), retryFailure);
                }
            }
        }
    }
}
