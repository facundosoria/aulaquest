package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import com.fasterxml.jackson.databind.JsonNode;

// isUsable runs before the eventId is reserved: an unusable event goes to the
// DLT without a processed_event row, so it can be sent again once fixed.
/**
 * Projects the payload of some event types of a raw source into a read model,
 * inside the transaction of the consumer that accepted the event.
 */
public interface EnvelopeProjection {

    /** Projection of a source that only stores its raw events. */
    EnvelopeProjection NONE = new EnvelopeProjection() {

        /** {@inheritDoc} */
        @Override
        public boolean handles(String eventType) {
            return false;
        }

        /** {@inheritDoc} */
        @Override
        public boolean isUsable(EventEnvelope<JsonNode> envelope) {
            return true;
        }

        /** {@inheritDoc} */
        @Override
        public void project(EventEnvelope<JsonNode> envelope) {
            // Nothing to project.
        }
    };

    /**
     * Tells whether the projection reads this event type.
     *
     * @param eventType event type of the envelope
     * @return true when its payload must be projected
     */
    boolean handles(String eventType);

    /**
     * Checks the payload of a handled type; it writes nothing.
     *
     * @param envelope the envelope read from the record
     * @return false when it is malformed and must be dead-lettered
     */
    boolean isUsable(EventEnvelope<JsonNode> envelope);

    /**
     * Projects a new (not duplicate) usable event of a handled type.
     *
     * @param envelope the accepted envelope
     */
    void project(EventEnvelope<JsonNode> envelope);
}
