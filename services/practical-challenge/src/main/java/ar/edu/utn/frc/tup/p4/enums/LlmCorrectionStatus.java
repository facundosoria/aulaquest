package ar.edu.utn.frc.tup.p4.enums;

/**
 * Status of an LLM correction.
 */
public enum LlmCorrectionStatus {

    /**
     * The correction is pending because the external model or rubric
     * is not available yet.
     */
    PENDING,

    /**
     * The correction is still in progress.
     */
    IN_PROGRESS,

    /**
     * The correction finished with an error.
     */
    ERROR,

    /**
     * The correction finished successfully.
     */
    DONE,

    /**
     * Evaluation ended without a grade because no usable chat exists.
     */
    NOT_EVALUATED,

    /**
     * Grade held for teacher review; not terminal.
     */
    UNDER_REVIEW
}
