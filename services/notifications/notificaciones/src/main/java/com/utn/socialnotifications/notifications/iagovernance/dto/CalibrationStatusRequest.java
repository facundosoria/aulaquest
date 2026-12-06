package com.utn.socialnotifications.notifications.iagovernance.dto;

import com.utn.socialnotifications.notifications.iagovernance.model.CalibrationStatus;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * Calibration status reported by the AI calibration engine (G02 HU2/6).
 *
 * <p>Feeds the calibration half of the projection. Approving requires the docente that approved,
 * which is the same rule the entity and the database enforce.
 *
 * @param courseId affected course.
 * @param status reported calibration status.
 * @param docenteId docente that approved, mandatory when the status is APROBADA.
 */
@SuppressWarnings("PMD.CommentSize")
public record CalibrationStatusRequest(
        @NotNull UUID courseId,
        @NotNull CalibrationStatus status,
        UUID docenteId) {

    /**
     * Validates that an approval carries the approving docente.
     *
     * @return true when the request is coherent.
     */
    @AssertTrue(message = "docenteId is mandatory when the calibration is APROBADA")
    public boolean isApprovalComplete() {
        return status != CalibrationStatus.APROBADA || docenteId != null;
    }
}
