package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Indicates that Roadmap rejected the student eligibility decision. */
public class StudentNotEligibleException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** Raw functional rejection code returned by Roadmap, when present. */
    private final String reason;

    /** Creates the eligibility rejection. */
    public StudentNotEligibleException() {
        this(null);
    }

    /** Creates the eligibility rejection with a specific reason.
     * @param rejectionReason ineligibility reason detail
     */
    public StudentNotEligibleException(String rejectionReason) {
        super("STUDENT_NOT_ELIGIBLE", HttpStatus.FORBIDDEN,
                rejectionReason == null || rejectionReason.isBlank()
                        ? "Student is not eligible to start this challenge"
                        : "Student is not eligible: " + rejectionReason);
        reason = rejectionReason;
    }

    /** Returns the Roadmap rejection code without restricting its vocabulary.
     * @return raw reason, or null when Roadmap supplied none
     */
    public String getReason() {
        return reason;
    }
}
