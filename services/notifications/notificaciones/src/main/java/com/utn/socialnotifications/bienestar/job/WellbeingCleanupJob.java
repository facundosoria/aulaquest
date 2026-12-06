package com.utn.socialnotifications.bienestar.job;

import com.utn.socialnotifications.bienestar.repository.WellbeingProcessedEventRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Removes the stale idempotency rows of the wellbeing consumers.
 *
 * <p>Only technical bookkeeping is deleted: the ids processed long ago and their timestamps. Student
 * data and history are never deleted anywhere in this module.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class WellbeingCleanupJob {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingCleanupJob.class);

    /** Idempotency store. */
    private final WellbeingProcessedEventRepository processedEventRepository;

    /** Retention of the processed event ids. */
    private final int retentionDays;

    /** Clock. */
    private final Clock clock;

    /**
     * Creates the job.
     *
     * @param processedEvents idempotency store.
     * @param processedEventRetentionDays retention in days.
     * @param serviceClock clock.
     */
    public WellbeingCleanupJob(final WellbeingProcessedEventRepository processedEvents,
                               @Value("${app.bienestar.processed-events-retention-days:30}")
                               final int processedEventRetentionDays,
                               final Clock serviceClock) {
        this.processedEventRepository = processedEvents;
        this.retentionDays = processedEventRetentionDays;
        this.clock = serviceClock;
    }

    /**
     * Deletes the processed event ids older than the retention.
     */
    @Scheduled(cron = "${app.bienestar.cleanup-cron:0 0 3 * * SUN}")
    @Transactional
    public void purgeProcessedEvents() {
        final Instant cutoff = clock.instant().minus(Duration.ofDays(retentionDays));
        final long deleted = processedEventRepository.deleteByProcessedAtBefore(cutoff);
        if (deleted > 0) {
            LOGGER.info("Deleted {} stale wellbeing processed events", deleted);
        }
    }
}
