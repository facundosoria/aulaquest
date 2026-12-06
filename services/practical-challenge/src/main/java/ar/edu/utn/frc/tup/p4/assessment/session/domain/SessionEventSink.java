package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import java.util.Map;
import java.util.UUID;

/**
 * Where the session events (CON-100) are appended: the SERVER stream of the HU-11
 * event store, or a mock that keeps them in memory while the mocks run on H2.
 * Payloads never hold a token, a code or any other secret.
 */
public interface SessionEventSink {

    /**
     * Appends an event to the record of a session.
     * @param sessionId the session the event belongs to
     * @param type the event type, for example {@code SESSION_STARTED}
     * @param payload the event payload
     */
    void append(UUID sessionId, String type, Map<String, Object> payload);

    /**
     * Indicates whether event writes persist durably and can be recovered
     * after restart.
     * @return true when event writes are durable
     */
    boolean isDurable();
}
