package ar.edu.utn.frc.tup.p4.entities;

/**
 * Evaluation status of the LLM calibration associated with a Course Cohort.
 */
public enum CalibrationStatus {

    /** Calibration has not yet been approved or rejected. */
    PENDING,

    /** Calibration was approved by the LLM Evaluation service. */
    APPROVED,

    /** Calibration was rejected by the LLM Evaluation service. */
    REJECTED
}
