package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.freshness.DataFreshnessDto;

import java.util.Collection;

/**
 * Freshness of a report that reads the cohort read model (HU10, #305), such as
 * the teacher panel or the risk. A report that reads the ingested data directly
 * uses {@link DataFreshnessProvider} instead.
 */
public interface ReadModelFreshnessProvider {

    // The usual entry point: the read model decides its own sources (T03, and
    // T02 only while its roster projection is on), so a report never waits for
    // a theme that does not feed it, e.g. T02 while contract C3 is open.
    /**
     * Computes, at read time, how fresh the read model is.
     *
     * @return the freshness of the report
     */
    DataFreshnessDto freshness();

    // An event already ingested but not projected yet is not in the read
    // model: a projection that fell behind makes the report stale even while
    // its sources keep publishing. Same rules as DataFreshnessProvider otherwise.
    /**
     * Computes, at read time, how fresh the read model is for the given sources.
     *
     * @param sourceTeams source themes the report reads from, at least one
     * @return the freshness of the report
     * @throws IllegalArgumentException when no source theme is given
     */
    DataFreshnessDto freshnessOf(Collection<String> sourceTeams);
}
