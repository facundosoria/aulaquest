package ar.edu.utn.frc.tup.p4.reporting.entities;

/**
 * Status of an internal reporting alert (HU14).
 */
public enum AlertStatus {
    /** Alert condition is actively breached. */
    ACTIVE,

    /** Alert condition was resolved and value returned within threshold bounds. */
    RESOLVED
}
