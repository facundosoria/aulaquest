package com.utn.socialnotifications.bienestar.job;

import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingRecalculationService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Bulk schedules of the wellbeing score.
 *
 * <p>The daily pass is needed because the constancy window moves even when no event arrives; the
 * Monday pass closes the week that just ended. Both only enqueue: the dispatcher does the work in
 * batches, so running these twice is harmless.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class WellbeingBulkRecalculationJob {

    /** Signals store. */
    private final WellbeingSignalsRepository signalsRepository;

    /** Queue. */
    private final WellbeingRecalculationService recalculationService;

    /**
     * Creates the job.
     *
     * @param signals signals store.
     * @param recalculations queue.
     */
    public WellbeingBulkRecalculationJob(final WellbeingSignalsRepository signals,
                                         final WellbeingRecalculationService recalculations) {
        this.signalsRepository = signals;
        this.recalculationService = recalculations;
    }

    /**
     * Enqueues every active pair once a day.
     */
    @Scheduled(cron = "${app.bienestar.daily-cron:0 0 4 * * *}")
    public void enqueueDailyRecalculation() {
        enqueueEveryActivePair();
    }

    /**
     * Enqueues every active pair when the week closes.
     */
    @Scheduled(cron = "${app.bienestar.week-close-cron:0 10 0 * * MON}")
    public void enqueueWeekCloseRecalculation() {
        enqueueEveryActivePair();
    }

    /** Maximum rows loaded per database round-trip. */
    private static final int PAGE_SIZE = 500;

    private void enqueueEveryActivePair() {
        int page = 0;
        Page<WellbeingSignals> batch;
        do {
            batch = signalsRepository.findByActiveTrue(PageRequest.of(page, PAGE_SIZE));
            for (final WellbeingSignals signals : batch) {
                recalculationService.enqueue(signals.getStudentId(), signals.getCourseId());
            }
            page++;
        } while (batch.hasNext());
    }
}
