package ar.edu.utn.frc.tup.p4.community.moderation.services;

import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityEventPublisher;
import ar.edu.utn.frc.tup.p4.community.moderation.repositories.PendingReportReminderRepository;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.PendingReportReminder;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Reminds designated moderators every two days while reports remain pending. */
@Component
@ConditionalOnProperty(name = "app.reports.reminders.enabled", havingValue = "true", matchIfMissing = true)
public class PendingReportReminderJob {

    /** Durable delivery claims. */
    private final PendingReportReminderRepository reminders;

    /** Transactional notification publisher. */
    private final CommunityEventPublisher publisher;

    /** Time source used for eligibility and delivery intervals. */
    private final Clock clock;

    /**
     * Creates the job with the system clock.
     *
     * @param pReminders delivery repository
     * @param pPublisher notification publisher
     */
    @Autowired
    public PendingReportReminderJob(final PendingReportReminderRepository pReminders,
                                    final CommunityEventPublisher pPublisher) {
        this(pReminders, pPublisher, Clock.systemUTC());
    }

    /**
     * Creates the job with an explicit clock.
     *
     * @param pReminders delivery repository
     * @param pPublisher notification publisher
     * @param pClock time source
     */
    public PendingReportReminderJob(final PendingReportReminderRepository pReminders,
                                    final CommunityEventPublisher pPublisher, final Clock pClock) {
        this.reminders = pReminders;
        this.publisher = pPublisher;
        this.clock = pClock;
    }

    /**
     * Claims due reminders and records their outbox events atomically.
     *
     * @return number of reminders recorded
     */
    @Scheduled(fixedDelayString = "${app.reports.reminders.fixed-delay:3600000}")
    @Transactional
    public int remindPendingReports() {
        final List<PendingReportReminder> due = reminders.claimDue(Instant.now(clock));
        due.forEach(publisher::reportsPending);
        return due.size();
    }
}
