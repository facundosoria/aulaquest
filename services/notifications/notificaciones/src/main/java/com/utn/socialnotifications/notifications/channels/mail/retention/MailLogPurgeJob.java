package com.utn.socialnotifications.notifications.channels.mail.retention;

import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties;
import com.utn.socialnotifications.notifications.channels.mail.repositories.MailLogRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("kafka")
public class MailLogPurgeJob {

    private final MailLogRepository repository;
    private final MailingProperties properties;

    public MailLogPurgeJob(final MailLogRepository mailLogRepository, final MailingProperties mailingProperties) {
        this.repository = mailLogRepository;
        this.properties = mailingProperties;
    }

    @Scheduled(cron = "0 0 3 * * *")
    @Transactional
    public void purgeOldLogs() {
        int days = Math.min(Math.max(properties.retentionDays(), 1), 90);
        repository.deleteOlderThan(Instant.now().minus(days, ChronoUnit.DAYS));
    }
}
