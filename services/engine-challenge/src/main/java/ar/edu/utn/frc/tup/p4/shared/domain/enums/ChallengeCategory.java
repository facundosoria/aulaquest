package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Identifies the execution category or origin of a challenge attempt.
 */
public enum ChallengeCategory {
    /** Standard curriculum challenge. */
    NORMAL,
    /** Life recovery challenge. */
    RECOVERY,
    /**
     * Lives profile that does not put a life at stake. The historical name is kept on
     * purpose: it identifies the lives profile, not an AI permission (that travels as
     * {@code llm_allowed}).
     */
    LLM
}
