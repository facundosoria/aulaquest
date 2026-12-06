package ar.edu.utn.frc.tup.p4.reporting.repositories;

import java.time.OffsetDateTime;

/**
 * Accepted events of one source team in one organization, all its history.
 */
public interface SourceEventTotals {

    /**
     * Team that published the events.
     *
     * @return the source team, e.g. T03
     */
    String getSourceTeam();

    /**
     * Accepted events of the team in the organization.
     *
     * @return the count, at least 1
     */
    long getEvents();

    /**
     * Instant the last of those events was accepted.
     *
     * @return the latest received_at of the team in the organization
     */
    OffsetDateTime getLastReceivedAt();
}
