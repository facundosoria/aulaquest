package ar.edu.utn.frc.tup.p4.tutor.domain;

/**
 * Strength of the anti-solution guardrails requested from LLM.
 */
public enum TutorRiskLevel {
    /** Only the optional expected solution is compared. */
    LOW,
    /** Code-shaped output is also rejected. */
    MEDIUM,
    /** Strict code-shaped output rejection. */
    HIGH
}
