package ar.edu.utn.frc.tup.p4.reporting.services.practice;

import ar.edu.utn.frc.tup.p4.reporting.configs.t05.PracticeClientConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the refresh of the attempt counts of Practicals (T05) every half hour
 * by default (reporting.practice.sync-cron). The lock keeps two replicas from
 * asking for the same courses at once.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = PracticeClientConfig.ENABLED_PROPERTY, havingValue = "true")
public class PracticeSummarySyncJob {

    /** The refresh. */
    private final PracticeSummarySyncService syncService;

    // A run asks for one course at a time, so its length grows with the number
    // of courses and with how slow Practicals is. If it outlives the lock, a
    // second replica starts over the same courses: the lock property
    // reporting.practice.sync-lock-at-most-for has to stay above the
    // duration the log of the service reports.
    /**
     * Refreshes the counts of every known course. A failure is logged and the
     * next run tries again: the stored counts stay as they were.
     */
    @Scheduled(cron = "${reporting.practice.sync-cron:0 */30 * * * *}")
    @SchedulerLock(name = "practiceSummarySync",
            lockAtMostFor = "${reporting.practice.sync-lock-at-most-for:PT20M}", lockAtLeastFor = "PT1M")
    public void run() {
        try {
            syncService.refreshAll();
        } catch (RuntimeException failure) {
            log.error("The refresh of the attempt summaries of Practicals failed", failure);
        }
    }
}
