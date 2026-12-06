package ar.edu.utn.frc.tup.p4.authoring.domain;

/**
 * Lifecycle of the change set proposal shown to the professor. A proposal is
 * only a reviewable document: neither accepting nor rejecting it touches Git.
 */
public enum AuthoringProposalStatus {

    /** Waiting for the professor's decision. */
    PENDING_REVIEW,

    /** Accepted; Monaco is updated locally. */
    ACCEPTED,

    /** The professor rejected the proposal. */
    REJECTED,

    /** The challenge version moved after the proposal was generated. */
    STALE,

    /** The review window expired before a decision. */
    EXPIRED
}
