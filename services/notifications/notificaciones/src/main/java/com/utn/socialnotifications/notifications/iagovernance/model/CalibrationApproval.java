package com.utn.socialnotifications.notifications.iagovernance.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Who approved a course's AI calibration, and when.
 *
 * <p>The pair is modelled together because the business rule is about both fields at once: an
 * approved calibration always records both, and an unapproved one records neither. Representing it
 * as a single nullable value removes the half-filled state entirely.
 *
 * @param approvedAt moment of the approval.
 * @param docenteId docente that approved the calibration.
 */
@SuppressWarnings("PMD.CommentSize")
public record CalibrationApproval(Instant approvedAt, UUID docenteId) {

    /**
     * Validates the approval.
     *
     * @param approvedAt approval timestamp.
     * @param docenteId approving docente.
     */
    public CalibrationApproval {
        Objects.requireNonNull(approvedAt, "approvedAt must not be null");
        Objects.requireNonNull(docenteId, "approvedByDocenteId must not be null");
    }
}
