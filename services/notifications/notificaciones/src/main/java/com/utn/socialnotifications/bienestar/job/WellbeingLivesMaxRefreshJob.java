package com.utn.socialnotifications.bienestar.job;

import com.utn.socialnotifications.bienestar.service.WellbeingLivesMaxRefreshService;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically reconciles the lives ceiling stored in the wellbeing signals with Courses.
 *
 * <p>It covers global PAR-12 changes and missed parameter events. Cohort changes are also refreshed
 * immediately by the courses listener.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class WellbeingLivesMaxRefreshJob {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingLivesMaxRefreshJob.class);

    /** Refresh work. */
    private final WellbeingLivesMaxRefreshService refreshService;

    /** Whether the job runs. */
    private final boolean enabled;

    /**
     * Creates the job.
     *
     * @param service refresh work.
     * @param refreshEnabled whether the job runs.
     */
    public WellbeingLivesMaxRefreshJob(
            final WellbeingLivesMaxRefreshService service,
            @Value("${app.bienestar.lives.refresh-enabled:true}") final boolean refreshEnabled) {
        this.refreshService = Objects.requireNonNull(service, "service must not be null");
        this.enabled = refreshEnabled;
    }

    /**
     * Refreshes every active course.
     */
    @Scheduled(cron = "${app.bienestar.lives.refresh-cron:0 15 * * * *}")
    public void refresh() {
        if (!enabled) {
            return;
        }
        try {
            refreshService.refreshAll();
        } catch (RuntimeException unavailable) {
            LOGGER.warn("Could not refresh the wellbeing lives ceilings: {}", unavailable.getMessage());
        }
    }
}
