package com.utn.socialnotifications.notifications.challenge;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.repository.CourseIaCalibrationRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Checks that the caller is the titular docente of the comisión before a
 * challenge text is composed.
 */
@Component
public class CommissionDocenteGuard {

    /** Local projection of who teaches each comisión. */
    private final CourseIaCalibrationRepository calibrations;

    /**
     * Creates the guard.
     *
     * @param calibrationRepository projection of the titular docente.
     */
    public CommissionDocenteGuard(final CourseIaCalibrationRepository calibrationRepository) {
        this.calibrations = calibrationRepository;
    }

    /**
     * Rejects the call unless {@code docenteId} is the projected titular of
     * {@code comisionId}.
     *
     * @param comisionId comisión the desafío belongs to.
     * @param docenteId docente claiming the action.
     */
    public void requireTitular(final UUID comisionId, final UUID docenteId) {
        CourseIaCalibration course = calibrations.findById(comisionId).orElse(null);
        if (course == null) {
            throw ApiException.commissionNotProjected();
        }
        if (docenteId == null || !docenteId.equals(course.getTitularDocenteId())) {
            throw ApiException.notTheDocente();
        }
    }
}
