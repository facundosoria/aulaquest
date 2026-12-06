package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Enumeration of challenge scopes where a shield or a boost can be applied.
 */
public enum ChallengeApplicability {

    /**
     * Applies to all challenge types.
     */
    ALL,

    /**
     * Active only during theoretical conceptual quizzes.
     */
    THEORETICAL_ONLY,

    /**
     * Active only during practical programming exercises in the IDE.
     */
    PRACTICAL_ONLY,

}
