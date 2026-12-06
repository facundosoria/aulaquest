package ar.edu.utn.frc.tup.p4.administration.dtos.llm.model;

/**
 * Lifecycle status of an LLM model managed by T07.
 * Local copy kept by each slice; the LLM domain lives in T07.
 */
public enum LlmModelStatus {
    /** Awaiting a review. */
    PENDING_REVIEW,
    /** Approved but not active. */
    APPROVED,
    /** Rejected. */
    REJECTED,
    /** Currently serving requests for its function. */
    ACTIVE,
    /** Previously active, kept as a fallback. */
    RESERVE,
    /** Retired. */
    RETIRED
}
