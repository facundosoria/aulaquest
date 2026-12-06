package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.services.overview.PlatformOverviewCounts;

/**
 * Reads the raw counts of the platform overview (B3) inside the caller's scope.
 */
public interface PlatformOverviewQuery {

    // An ADMIN reads the whole platform; any other caller is denied (403)
    // before a single row is read.
    /**
     * Resolves the caller's scope for the whole platform and reads the counts
     * the row level security lets through.
     *
     * @return the counts
     */
    PlatformOverviewCounts findCounts();
}
