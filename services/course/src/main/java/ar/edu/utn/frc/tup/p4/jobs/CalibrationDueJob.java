package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CalibrationDueNotifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * Once a day, announces the DRAFT cohorts that entered the alert window today or
 * yesterday, that is, those starting six or seven days ahead. No state is kept:
 * each cohort is announced on those two days, so one missed run is covered and
 * the consumer, which treats the event as a snapshot, absorbs the repetition. A
 * cohort created or changed inside the window is announced by the notifier at
 * that moment.
 */
@Component
public class CalibrationDueJob {

    /** Records a cohort or a run that failed. */
    private static final Logger LOG = LoggerFactory.getLogger(CalibrationDueJob.class);

    /** Finds the cohorts entering the alert window. */
    private final CourseCohortRepository cohortRepository;

    /** Builds and sends the snapshot of each cohort. */
    private final CalibrationDueNotifier notifier;

    /** Whether the job is switched on. */
    private final boolean enabled;

    /**
     * Creates the job.
     * @param repository Course Cohort repository
     * @param calibrationDueNotifier notifier of DRAFT cohorts whose calibration is due
     * @param jobEnabled whether the daily pass runs
     */
    public CalibrationDueJob(CourseCohortRepository repository,
                             CalibrationDueNotifier calibrationDueNotifier,
                             @Value("${app.calibration-due.enabled:true}") boolean jobEnabled) {
        this.cohortRepository = repository;
        this.notifier = calibrationDueNotifier;
        this.enabled = jobEnabled;
    }

    /** Runs one pass; a failing cohort is logged and the rest still go out. */
    @Scheduled(cron = "${app.calibration-due.cron:0 0 8 * * *}")
    public void run() {
        if (!enabled) {
            return;
        }
        LocalDate weekAhead = LocalDate.now().plusDays(CalibrationDueNotifier.ALERT_WINDOW_DAYS);
        try {
            for (CourseCohort cohort : cohortRepository.findUsingAiWithoutCalibrationStartingBetween(
                    CohortStatus.DRAFT, CalibrationStatus.APPROVED, weekAhead.minusDays(1), weekAhead)) {
                announce(cohort);
            }
        } catch (RuntimeException exception) {
            LOG.error("The calibration due job failed; it will run again", exception);
        }
    }

    private void announce(CourseCohort cohort) {
        try {
            notifier.notifyIfDue(cohort);
        } catch (RuntimeException exception) {
            LOG.error("Could not announce the calibration due for cohort {}", cohort.getId(), exception);
        }
    }
}
