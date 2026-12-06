package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.services.enrollment.StudentNumberBackfillService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Completes from Users the legajo of the enrollments that have none, a while after
 * startup and then daily. On by default: it only writes empty legajos, so replicas
 * and repeated passes are harmless. Requires @EnableScheduling.
 */
@Component
@ConditionalOnProperty(name = "app.repair.student-numbers.enabled", havingValue = "true", matchIfMissing = true)
public class StudentNumberBackfillJob {

    /** Records a pass that failed. */
    private static final Logger LOG = LoggerFactory.getLogger(StudentNumberBackfillJob.class);

    /** Backfill rules. */
    private final StudentNumberBackfillService backfillService;

    /**
     * Creates the job.
     * @param service backfill rules
     */
    public StudentNumberBackfillJob(StudentNumberBackfillService service) {
        this.backfillService = service;
    }

    /** Runs one pass; a failure is logged so the next pass still happens. */
    @Scheduled(initialDelayString = "${app.repair.student-numbers.initial-delay-ms:300000}",
            fixedDelayString = "${app.repair.student-numbers.interval-ms:86400000}")
    public void run() {
        try {
            backfillService.backfill();
        } catch (RuntimeException exception) {
            LOG.error("The legajo backfill failed; it will run again", exception);
        }
    }
}
