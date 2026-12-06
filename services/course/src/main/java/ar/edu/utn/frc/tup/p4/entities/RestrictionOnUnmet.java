package ar.edu.utn.frc.tup.p4.entities;

/** Presentation policy used when a restriction set is not satisfied. */
public enum RestrictionOnUnmet {
    /** Omit the protected element from the student view. */
    HIDDEN,
    /** Show safe metadata for the protected element as locked. */
    LOCKED
}
