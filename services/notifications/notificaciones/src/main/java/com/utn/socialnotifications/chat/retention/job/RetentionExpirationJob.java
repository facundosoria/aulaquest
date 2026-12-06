package com.utn.socialnotifications.chat.retention.job;

import com.utn.socialnotifications.chat.retention.service.RetentionExpirationService;
import java.time.Instant;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Retention expiration sweeps, only when the {@code retention} Spring profile is active.
 *
 * <p>PAL product leaves chat retention as a no-op, so the default runtime does not schedule
 * this job. Activate the profile only if a deployment still needs the old HU 5/2 sweep.</p>
 */
@Component
@Profile("retention")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class RetentionExpirationJob {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(RetentionExpirationJob.class);

    /** Retention expiration service. */
    private final RetentionExpirationService expirationService;

    /**
     * Creates the retention expiration job.
     *
     * @param service retention expiration service.
     */
    public RetentionExpirationJob(final RetentionExpirationService service) {
        this.expirationService = Objects.requireNonNull(service, "service must not be null");
    }

    /**
     * Executes the retention expiration sweep on a configurable cron schedule.
     */
    @Scheduled(cron = "${app.chat.retention.expiration-cron:0 0 2 * * *}")
    public void run() {
        LOGGER.info("Starting scheduled retention expiration sweep");
        final int processed = expirationService.processDueRetention(Instant.now());
        LOGGER.info("Completed scheduled retention expiration sweep, processed {} channels", processed);
    }
}
