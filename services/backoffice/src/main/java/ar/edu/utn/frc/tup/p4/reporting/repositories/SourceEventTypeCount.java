package ar.edu.utn.frc.tup.p4.reporting.repositories;

/**
 * Accepted events of one source team and event type within a period.
 */
public interface SourceEventTypeCount {

    /**
     * Team that published the events.
     *
     * @return the source team, e.g. T03
     */
    String getSourceTeam();

    /**
     * eventType of the events counted.
     *
     * @return the event type, e.g. CHALLENGE_COMPLETED
     */
    String getEventType();

    /**
     * Accepted events of the team and type within the period.
     *
     * @return the count, at least 1
     */
    long getEvents();
}
