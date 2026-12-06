package com.utn.socialnotifications.notifications.iagovernance.model;

/**
 * Status of a course's AI calibration, as projected locally from the calibration engine.
 */
@SuppressWarnings("PMD.CommentSize")
public enum CalibrationStatus {

    /** No calibration run has been recorded for the course yet. */
    NO_CALIBRADA,

    /** A calibration run started but has not been approved. */
    EN_PROCESO,

    /** The docente approved the calibration; the course may start. */
    APROBADA
}
