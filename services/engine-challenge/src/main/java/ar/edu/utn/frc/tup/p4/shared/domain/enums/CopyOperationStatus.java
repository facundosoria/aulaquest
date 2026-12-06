package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/** Lifecycle of a copy operation between course cohorts. */
public enum CopyOperationStatus {
    /** Accepted; the remote content copy is not confirmed yet. */
    PENDING,
    /** Destination challenge, content and publication are all confirmed. */
    COMPLETED,
    /** The copy was refused or its content could not be duplicated. */
    FAILED
}
