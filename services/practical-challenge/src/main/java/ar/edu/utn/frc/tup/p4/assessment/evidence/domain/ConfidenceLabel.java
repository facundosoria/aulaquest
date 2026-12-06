package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

/**
 * Confidence labels of CON-500. {@code ATTESTED} and {@code CLIENT_REPORTED} are
 * stored; {@code CORROBORATED} is assigned at read time and never stored.
 */
public enum ConfidenceLabel {
    /** Written by the backend from its own observation. */
    ATTESTED,
    /** Declared by the client machine. */
    CLIENT_REPORTED,
    /** A client item matched by attested evidence under a rule (read time only). */
    CORROBORATED
}
