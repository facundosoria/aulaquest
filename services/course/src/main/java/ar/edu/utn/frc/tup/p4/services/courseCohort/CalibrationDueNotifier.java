package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortCalibrationDue;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Tells IA governance about DRAFT cohorts that cannot be activated without an
 * approved AI calibration and start within a week. The snapshot is stateless:
 * the daily job sends it again while the cohort keeps qualifying, and the
 * consumer keeps the latest one.
 */
@Service
public class CalibrationDueNotifier {

    /** Days before the start date when the cohort enters the alert window. */
    public static final int ALERT_WINDOW_DAYS = 7;

    /** Only the titular role is someone to warn; GESTOR and read-only are left out. */
    private static final List<CohortProfessorRole> TITULAR_ROLES = List.of(CohortProfessorRole.PROFESSOR);

    /** Reads the titular professors as they are after the change. */
    private final CourseCohortProfessorRepository professorRepository;

    /** Carries the payload to the after-commit dispatcher. */
    private final ApplicationEventPublisher applicationEvents;

    /**
     * Creates the notifier.
     * @param professors repository of professor assignments
     * @param events Spring application event publisher
     */
    public CalibrationDueNotifier(CourseCohortProfessorRepository professors,
                                  ApplicationEventPublisher events) {
        this.professorRepository = professors;
        this.applicationEvents = events;
    }

    /**
     * Tells whether the cohort needs the calibration alert today.
     * @param cohort cohort to evaluate
     * @return true for an active DRAFT cohort that uses AI, has no approved
     *         calibration and starts within the alert window
     */
    public boolean requiresAlert(CourseCohort cohort) {
        return cohort != null && cohort.isActive() && dueRegardlessOfActive(cohort);
    }

    /**
     * Sends the snapshot when the cohort needs the alert. Must run inside the
     * transaction that loaded or changed the cohort.
     * @param cohort saved cohort
     */
    public void notifyIfDue(CourseCohort cohort) {
        if (requiresAlert(cohort)) {
            announce(cohort);
        }
    }

    /**
     * Sends the snapshot after a change of the start date or the AI usage. A
     * cohort that needed the alert before the change is announced even if it
     * no longer does, so the consumer can drop the pending alert.
     * @param cohort saved cohort
     * @param requiredBefore whether the cohort needed the alert before the change
     */
    public void notifyChange(CourseCohort cohort, boolean requiredBefore) {
        if (requiredBefore || requiresAlert(cohort)) {
            announce(cohort);
        }
    }

    /**
     * Sends the snapshot, with {@code active = false}, when a cohort that
     * needed the alert was just deactivated, so the consumer drops it.
     * @param cohort cohort already deactivated
     */
    public void notifyDeactivated(CourseCohort cohort) {
        if (cohort != null && dueRegardlessOfActive(cohort)) {
            announce(cohort);
        }
    }

    private boolean dueRegardlessOfActive(CourseCohort cohort) {
        if (cohort.getStatus() != CohortStatus.DRAFT
                || (!cohort.isAiEnabled() && cohort.getAiRequestedAt() == null)
                || cohort.getCalibrationStatus() == CalibrationStatus.APPROVED
                || cohort.getStartDate() == null) {
            return false;
        }
        LocalDate today = LocalDate.now();
        LocalDate start = cohort.getStartDate();
        return !start.isBefore(today) && !start.isAfter(today.plusDays(ALERT_WINDOW_DAYS));
    }

    private void announce(CourseCohort cohort) {
        List<UUID> titularProfessorIds = professorRepository
                .findByCourseCohortIdAndRoleInAndActiveTrue(cohort.getId(), TITULAR_ROLES).stream()
                .map(CourseCohortProfessor::getProfessorId)
                .distinct()
                .toList();
        UUID courseBaseId = cohort.getCourseBase() != null ? cohort.getCourseBase().getId() : null;
        applicationEvents.publishEvent(new CourseCohortCalibrationDue(
                cohort.getId(),
                courseBaseId,
                cohort.getStartDate(),
                cohort.isAiEnabled(),
                cohort.getAiRequestedAt(),
                cohort.isActive(),
                // Zone the start date and the alert window are read in: the container's.
                ZoneId.systemDefault().getId(),
                titularProfessorIds,
                cohort.getCreatedUser(),
                Instant.now()));
    }
}
