package ar.edu.utn.frc.tup.p4.tutor.domain;

/** Persisted local outcome; failure details never contain provider payloads. */
public enum TutorInteractionOutcome {
    /** Reserved before contacting the provider. */
    PENDING,
    /** Valid completed response. */
    COMPLETED,
    /** Valid blocked response. */
    BLOCKED,
    /** Valid unavailable response or unavailable transport. */
    UNAVAILABLE,
    /** Transport deadline exceeded. */
    TIMED_OUT,
    /** Provider quota rejected the request. */
    QUOTA_REJECTED,
    /** Response violated the provider contract. */
    INVALID_RESPONSE,
    /** Server-owned private reference failure, before contacting the provider. */
    REFERENCE_INVALID,
    /** The material selected by the learner was rejected by the tutor. */
    SELECTION_INVALID,
    /** Unexpected provider failure. */
    ERROR
}
