package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;

import java.util.Collection;

/**
 * Freshness of the data behind a report (HU10, 10-M1). Every report endpoint
 * declares the source themes it reads from and adds the result to its
 * response, e.g. the teacher panel asks for T03 and T02.
 */
public interface DataFreshnessProvider {

    // A source without events is listed as NO_EVENTS and makes the report
    // stale; the report itself does not fail. Teams match in any case ("t03" is
    // "T03"); blanks and repeats are ignored.
    /**
     * Computes, at read time, how fresh the given sources are.
     *
     * @param sourceTeams source themes the report reads from, at least one
     * @return the freshness of the report
     * @throws IllegalArgumentException when no source theme is given
     */
    DataFreshnessDto freshnessOf(Collection<String> sourceTeams);
}
