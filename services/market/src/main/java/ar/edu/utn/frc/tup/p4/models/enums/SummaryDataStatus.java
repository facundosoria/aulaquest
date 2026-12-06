package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Whether an aggregated dashboard summary had data to aggregate (issue #272,
 * dashboard rule 4: no data is not the same as zero).
 */
public enum SummaryDataStatus {

    /**
     * At least one closed order fell in the period.
     */
    OK,

    /**
     * No closed order fell in the period: the counters are zero because
     * nothing happened yet, not because a value could not be computed.
     */
    NO_DATA
}
