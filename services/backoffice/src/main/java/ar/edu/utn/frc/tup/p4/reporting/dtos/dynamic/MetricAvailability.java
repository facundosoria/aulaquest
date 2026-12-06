package ar.edu.utn.frc.tup.p4.reporting.dtos.dynamic;

/**
 * Whether a metric of the catalog can be used in a report today (US-15).
 * The catalog tells the user which metrics wait for a contract with another
 * theme and which will not be supplied.
 */
public enum MetricAvailability {

    /** The metric can be used now. */
    AVAILABLE,

    /** The metric depends on a contract with another theme that is not agreed yet. */
    AWAITING_CONTRACT,

    /** The source does not supply the data, even with the contract agreed. */
    NOT_PROVIDED
}
