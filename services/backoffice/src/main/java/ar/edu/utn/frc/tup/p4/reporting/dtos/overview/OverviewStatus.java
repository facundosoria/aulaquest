package ar.edu.utn.frc.tup.p4.reporting.dtos.overview;

/**
 * Whether a block of the platform overview carries values, and why not.
 */
public enum OverviewStatus {

    /** The values are computed and shown. */
    AVAILABLE,

    /** There is nothing to compute yet; the values are null, never zero. */
    NO_DATA,

    /** Fewer students than PAR-18: the values are null so nobody is identified. */
    INSUFFICIENT_SAMPLE
}
