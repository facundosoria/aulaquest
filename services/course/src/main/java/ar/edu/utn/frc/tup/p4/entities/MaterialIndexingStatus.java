package ar.edu.utn.frc.tup.p4.entities;

/** Where a published file stands in the AI tutor's indexing (llm-service). */
public enum MaterialIndexingStatus {

    /** Announced, still waiting for llm-service to answer. */
    PENDING,

    /** Indexed and available to the tutor. */
    INDEXED,

    /** llm-service gave up; the reason is kept next to the status. */
    FAILED
}
