package ar.edu.utn.frc.tup.p4.shared.error;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import org.springframework.http.HttpStatus;

/** The challenge does not admit the requested attempt type. */
public class AttemptCategoryNotAllowedException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** Refusal reason indicating the cohort does not have AI enabled. */
    public static final String REASON_COURSE_AI_DISABLED = "COURSE_AI_DISABLED";

    /** Refusal reason indicating Roadmap reports the node AI policy as disabled. */
    public static final String REASON_NODE_AI_DISABLED = "NODE_AI_DISABLED";

    /** Attempt category that was refused. */
    private final ChallengeCategory category;

    /** Distinguishable refusal reason code, or null if unspecified. */
    private final String reason;

    /** Creates the conflict for a recovery or LLM attempt the challenge does not allow.
     * @param refusedCategory the attempt category that was refused
     */
    public AttemptCategoryNotAllowedException(ChallengeCategory refusedCategory) {
        this(refusedCategory, null);
    }

    /** Creates the conflict with an explicit refusal reason.
     * @param refusedCategory the attempt category that was refused
     * @param refusalReason distinguishable reason code,
     *                      e.g. {@link #REASON_COURSE_AI_DISABLED}
     */
    public AttemptCategoryNotAllowedException(ChallengeCategory refusedCategory, String refusalReason) {
        super("ATTEMPT_TYPE_NOT_ALLOWED", HttpStatus.CONFLICT,
                "This challenge does not allow the requested attempt type");
        this.category = refusedCategory;
        this.reason = refusalReason;
    }

    /** @return the attempt category that was refused */
    public ChallengeCategory getCategory() {
        return category;
    }

    /** @return the distinguishable refusal reason code, or null */
    public String getReason() {
        return reason;
    }
}
