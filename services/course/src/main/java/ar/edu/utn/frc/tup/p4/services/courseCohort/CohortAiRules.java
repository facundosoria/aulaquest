package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.ActiveCalibration;
import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;

import java.time.Instant;
import java.util.UUID;

/**
 * Rules for turning the AI usage of a Course Cohort on or off. The calibration
 * truth now comes from LLM Evaluation: the caller verifies it before enabling
 * AI, or records the teacher request so calibration can start. Turning AI off
 * is always immediate and clears any pending request.
 */
public final class CohortAiRules {

    private CohortAiRules() {
    }

    /**
     * Tells whether the request turns AI on.
     *
     * @param cohort cohort being updated
     * @param requested requested AI usage, possibly null
     * @return true for an explicit request while AI is off, even with a pending
     *         request, so a calibration activated meanwhile is verified again
     */
    public static boolean isTurningOn(CourseCohort cohort, Boolean requested) {
        return Boolean.TRUE.equals(requested) && !cohort.isAiEnabled();
    }

    /**
     * Tells whether the request turns AI off.
     *
     * @param cohort cohort being updated
     * @param requested requested AI usage, possibly null
     * @return true only for an explicit true to false transition
     */
    public static boolean isTurningOff(CourseCohort cohort, Boolean requested) {
        return Boolean.FALSE.equals(requested)
                && (cohort.isAiEnabled() || cohort.getAiRequestedAt() != null);
    }

    /**
     * Enables AI and clears a previous request, already satisfied.
     *
     * @param cohort cohort to update
     */
    public static void enable(CourseCohort cohort) {
        cohort.setAiEnabled(true);
        cohort.setAiRequestedAt(null);
        cohort.setAiRequestedBy(null);
    }

    /**
     * Disables AI immediately and cancels any pending request.
     *
     * @param cohort cohort to update
     */
    public static void disable(CourseCohort cohort) {
        cohort.setAiEnabled(false);
        cohort.setAiRequestedAt(null);
        cohort.setAiRequestedBy(null);
    }

    /**
     * Applies an active calibration confirmed synchronously. It never moves the
     * event timestamp backwards and clears any pending request.
     *
     * @param cohort cohort to update
     * @param calibration calibration reported as active by LLM Evaluation
     */
    public static void applyVerifiedCalibration(CourseCohort cohort, ActiveCalibration calibration) {
        cohort.setAiEnabled(true);
        cohort.setCalibrationStatus(CalibrationStatus.APPROVED);
        // The HTTP endpoint does not expose the activation id: clear it so a
        // later suspension of any activation is not discarded as stale.
        cohort.setCalibrationActivationId(null);
        if (calibration.activatedAt() != null
                && (cohort.getCalibrationEventAt() == null
                || !calibration.activatedAt().isBefore(cohort.getCalibrationEventAt()))) {
            cohort.setCalibrationEventAt(calibration.activatedAt());
        }
        cohort.setAiRequestedAt(null);
        cohort.setAiRequestedBy(null);
    }

    /**
     * Records the teacher's request for AI while there is no active calibration;
     * AI stays off, and a pending request keeps its original moment and teacher.
     *
     * @param cohort cohort to update
     * @param requestedBy teacher who asked for AI
     * @param requestedAt moment of the request
     */
    public static void requestAi(CourseCohort cohort, UUID requestedBy, Instant requestedAt) {
        cohort.setAiEnabled(false);
        cohort.setCalibrationStatus(CalibrationStatus.PENDING);
        if (cohort.getAiRequestedAt() == null) {
            cohort.setAiRequestedAt(requestedAt);
            cohort.setAiRequestedBy(requestedBy);
        }
    }
}
