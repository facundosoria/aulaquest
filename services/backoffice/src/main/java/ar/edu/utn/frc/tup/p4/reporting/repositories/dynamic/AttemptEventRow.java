package ar.edu.utn.frc.tup.p4.reporting.repositories.dynamic;

import java.time.OffsetDateTime;

/**
 * Columns of a stored challenge event that the dynamic report engine reads
 * (US-15): a projection, so the whole entity is never loaded.
 */
public interface AttemptEventRow {

    /**
     * Gives the id of the event, carried by its envelope.
     *
     * @return the event id
     */
    String getEventId();

    /**
     * Gives the timestamp of the event, set by its producer.
     *
     * @return the instant the event occurred at
     */
    OffsetDateTime getOccurredAt();

    /**
     * Gives the type of the event.
     *
     * @return the event type
     */
    String getEventType();

    /**
     * Gives the payload of the event, as it was received.
     *
     * @return the payload as JSON text
     */
    String getPayload();
}
