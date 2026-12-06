package ar.edu.utn.frc.tup.p4.vpcr.exceptions;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengeValidationProblem;

import java.util.List;

/**
 * Signals invalid caller-provided VPCR content or submission data.
 */
public class VpcrValidationException extends RuntimeException {

    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /** Stable wire error code. */
    private final PracticalErrorCode errorCode;
    /** Structured validation problems, when the failure comes from authoring. */
    private final List<ReviewChallengeValidationProblem> problems;

    /**
     * Creates a VPCR submission validation failure.
     *
     * @param message validation detail
     */
    public VpcrValidationException(String message) {
        this(PracticalErrorCode.PRACTICAL_REVIEW_SUBMISSION_INVALID, message);
    }

    /**
     * Creates a VPCR validation failure with its wire error code.
     *
     * @param code VPCR error code
     * @param message validation detail
     */
    public VpcrValidationException(PracticalErrorCode code, String message) {
        this(code, message, List.of());
    }

    /** Creates a VPCR validation failure with structured problems.
     * @param code VPCR error code
     * @param message validation detail
     * @param validationProblems structured problems
     */
    public VpcrValidationException(PracticalErrorCode code, String message,
            List<ReviewChallengeValidationProblem> validationProblems) {
        super(message);
        this.errorCode = code;
        this.problems = List.copyOf(validationProblems);
    }

    /** Creates a VPCR validation failure with structured problems and its cause.
     * @param code VPCR error code
     * @param message validation detail
     * @param validationProblems structured problems
     * @param cause original failure
     */
    public VpcrValidationException(PracticalErrorCode code, String message,
            List<ReviewChallengeValidationProblem> validationProblems, Throwable cause) {
        super(message, cause);
        this.errorCode = code;
        this.problems = List.copyOf(validationProblems);
    }

    /** Creates a validation failure while preserving its cause.
     * @param code stable error code
     * @param message validation detail
     * @param cause original failure
     */
    public VpcrValidationException(PracticalErrorCode code, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = code;
        this.problems = List.of();
    }

    /**
     * Returns the stable error code for the validation failure.
     *
     * @return VPCR error code
     */
    public PracticalErrorCode getErrorCode() {
        return errorCode;
    }

    /** Returns the structured authoring problems.
     * @return immutable validation problems
     */
    public List<ReviewChallengeValidationProblem> getProblems() {
        return problems;
    }
}
