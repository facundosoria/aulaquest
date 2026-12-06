package ar.edu.utn.frc.tup.p4.reporting.repositories;

/**
 * Number of accepted events of one source team within a time window.
 */
public interface SourceEventCount {

    /**
     * Team that published the events.
     *
     * @return the source team, e.g. T03
     */
    String getSourceTeam();

    /**
     * Accepted events of the team within the window.
     *
     * @return the count, at least 1
     */
    long getEvents();
}
