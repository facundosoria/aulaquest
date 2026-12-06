package ar.edu.utn.frc.tup.p4.reporting.dtos.panel;

/**
 * Where the Backoffice read the PAR-12 lives capacity of a cohort from.
 */
public enum LivesConfigSource {

    /** Effective configuration of the cohort answered by course-service (T02). */
    COHORT,

    /** Global PAR-12 of the Backoffice: T02 is off, failed or gave no usable value. */
    GLOBAL,

    /** Factory value: neither T02 nor the global PAR-12 gave a usable value. */
    FACTORY_DEFAULT
}
