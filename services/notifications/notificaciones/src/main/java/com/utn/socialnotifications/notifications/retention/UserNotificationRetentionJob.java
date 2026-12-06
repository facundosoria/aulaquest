package com.utn.socialnotifications.notifications.retention;

import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Scheduled job to purge expired read in-app notifications from user storage.
 */
@Component
public class UserNotificationRetentionJob {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(UserNotificationRetentionJob.class);

    /** Minimum allowed retention days to protect active data. */
    public static final int MIN_RETENTION_DAYS = 7;

    /** Repository for user in-app notifications. */
    private final UserNotificationRepository userNotificationRepository;

    /** Retention properties. */
    private final NotificationRetentionProperties properties;

    /** System clock. */
    private final Clock clock;

    /**
     * Creates the retention job.
     *
     * @param repository user notification repository.
     * @param props retention properties.
     */
    @Autowired
    public UserNotificationRetentionJob(final UserNotificationRepository repository,
                                        final NotificationRetentionProperties props) {
        this(repository, props, Clock.systemUTC());
    }

    /**
     * Creates the retention job with custom clock for testing.
     *
     * @param repository user notification repository.
     * @param props retention properties.
     * @param jobClock system clock.
     */
    public UserNotificationRetentionJob(final UserNotificationRepository repository,
                                        final NotificationRetentionProperties props,
                                        final Clock jobClock) {
        this.userNotificationRepository = repository;
        this.properties = props;
        this.clock = jobClock;
    }

    /**
     * Purges read and archived notifications older than the retention threshold.
     * Runs daily at 04:00 AM server time.
     *
     * @return purge response with statistics and cutoff time.
     */
    @Scheduled(cron = "${app.notifications.retention.cron:0 0 4 * * *}")
    @Transactional
    public NotificationPurgeResponse purgeExpiredNotifications() {
        if (!properties.enabled()) {
            LOGGER.debug("Notification retention purge job is disabled");
            return new NotificationPurgeResponse(0, Instant.now(clock), Instant.now(clock));
        }

        int days = Math.max(properties.retentionDays(), MIN_RETENTION_DAYS);
        Instant cutoff = Instant.now(clock).minus(days, ChronoUnit.DAYS);

        int readDeleted = userNotificationRepository.deleteReadOlderThan(cutoff);
        int archivedDeleted = userNotificationRepository.deleteArchivedOlderThan(cutoff);
        int total = readDeleted + archivedDeleted;

        LOGGER.info("Purged {} expired notifications (read={}, archived={}, cutoff={})",
                total, readDeleted, archivedDeleted, cutoff);
        return new NotificationPurgeResponse(total, cutoff, Instant.now(clock));
    }
}
