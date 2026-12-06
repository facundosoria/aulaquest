package ar.edu.utn.frc.tup.p4.services.attendance;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Runs the absence alert check once the attendance change commits, off the
 * request thread. A failure here is only logged: it must never reach the
 * professor who saved the attendance.
 */
@Component
public class AbsenceAlertTrigger {

    /** Records a check that failed. */
    private static final Logger LOG = LoggerFactory.getLogger(AbsenceAlertTrigger.class);

    /** Finds the students that entered the alert and stores their state. */
    private final AbsenceAlertEvaluator evaluator;

    /**
     * Creates the trigger.
     * @param alertEvaluator checks the students of a cohort
     */
    public AbsenceAlertTrigger(AbsenceAlertEvaluator alertEvaluator) {
        this.evaluator = alertEvaluator;
    }

    /**
     * Checks the cohort after the attendance change is committed.
     * fallbackExecution keeps it working outside a transaction.
     * @param request cohort whose attendance changed
     */
    @EventListener
    public void onAttendanceChanged(AbsenceReevaluationRequested request) {
        try {
            evaluator.evaluate(request.courseCohortId());
        } catch (RuntimeException failure) {
            LOG.warn("The absence alerts of cohort {} could not be checked", request.courseCohortId(), failure);
        }
    }
}
